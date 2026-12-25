import { useCallback, useEffect, useLayoutEffect, useRef, useState } from "react";
import {
  updateEditorFields,
  VersionConflictError,
  type JokeDetail,
} from "../api/client.ts";

export type SaveStatus = "idle" | "saving" | "saved" | "conflict" | "error";

export interface UseJokeEditorResult {
  introDraft: string;
  setIntroDraft: React.Dispatch<React.SetStateAction<string>>;
  endingDraft: string;
  setEndingDraft: React.Dispatch<React.SetStateAction<string>>;
  version: number;
  saveStatus: SaveStatus;
  /** Calls PUT /api/jokes/{id}/editor with sequence-number race protection.
   *  Returns the updated JokeDetail on success (latest save wins), null when
   *  the response was for a stale (superseded) save or the component unmounted.
   *  Throws for all real errors (VersionConflictError, UnauthorizedError, etc.) —
   *  the caller is responsible for routing those. */
  save: () => Promise<JokeDetail | null>;
  /** Sync the tracked version after an external update (e.g. load/refresh).
   *  Also resets saveStatus to idle to clear any stale conflict/error. */
  syncVersion: (v: number) => void;
  /** Sync the "last saved on server" baseline (call after a fresh load so that
   *  discardChanges has the right target and the dirty-check is accurate). */
  syncContent: (intro: string, ending: string) => void;
  /** Cancel any pending debounce and await an immediate save if the draft is
   *  dirty.  Errors are suppressed so the caller (navigation) is never blocked. */
  flushPendingSave: () => Promise<void>;
  /** Revert intro/endingDraft to the last server state without a network call.
   *  Clears saveStatus to idle and cancels any pending autosave timer. */
  discardChanges: () => void;
  /** Always holds the latest server-confirmed version. Updated synchronously
   *  inside save() so it is correct to read after `await flushPendingSave()`,
   *  without waiting for a React re-render. */
  versionRef: { readonly current: number };
  /** Always holds the current save status. Updated synchronously inside save()
   *  and syncVersion() so it is correct to read after `await flushPendingSave()`. */
  saveStatusRef: { current: SaveStatus };
  /** Returns true when the current draft differs from the last server-confirmed
   *  content. Safe to call from async contexts — reads refs, not React state. */
  checkIsDirty: () => boolean;
}

export function introFromDetail(d: JokeDetail): string {
  if (d.punchlineStart === null) return d.content;
  return d.content.substring(0, codePointsToUtf16(d.content, d.punchlineStart));
}

export function endingFromDetail(d: JokeDetail): string {
  if (d.punchlineStart === null) return "";
  return d.content.substring(codePointsToUtf16(d.content, d.punchlineStart));
}

function codePointsToUtf16(str: string, codePoints: number): number {
  let count = 0;
  let i = 0;
  while (count < codePoints && i < str.length) {
    const cp = str.codePointAt(i)!;
    i += cp > 0xffff ? 2 : 1;
    count++;
  }
  return i;
}

// ── sessionStorage helpers ────────────────────────────────────────────────────

function draftKey(jokeId: number, version: number): string {
  return `bank-zartow:editor-draft:${jokeId}:${version}`;
}

function readDraft(jokeId: number, version: number): { introDraft: string; endingDraft: string } | null {
  try {
    const raw = sessionStorage.getItem(draftKey(jokeId, version));
    if (raw === null) return null;
    return JSON.parse(raw) as { introDraft: string; endingDraft: string };
  } catch {
    return null;
  }
}

function writeDraft(jokeId: number, version: number, introDraft: string, endingDraft: string): void {
  try {
    sessionStorage.setItem(draftKey(jokeId, version), JSON.stringify({ introDraft, endingDraft }));
  } catch {
    // sessionStorage unavailable (private mode, full, etc.)
  }
}

function removeDraft(jokeId: number, version: number): void {
  try {
    sessionStorage.removeItem(draftKey(jokeId, version));
  } catch {}
}

/** Removes all editor draft keys for every jokeId. Call on logout. */
export function clearAllEditorDrafts(): void {
  try {
    const prefix = "bank-zartow:editor-draft:";
    const keys: string[] = [];
    for (let i = 0; i < sessionStorage.length; i++) {
      const k = sessionStorage.key(i);
      if (k !== null && k.startsWith(prefix)) keys.push(k);
    }
    for (const k of keys) sessionStorage.removeItem(k);
  } catch {}
}

// ─────────────────────────────────────────────────────────────────────────────

const AUTOSAVE_DEBOUNCE_MS = 1500;
const SAVED_BANNER_MS = 2000;

export function useJokeEditor(
  jokeId: number,
  initialIntro: string,
  initialEnding: string,
  initialVersion: number,
): UseJokeEditorResult {
  const [introDraft, setIntroDraft] = useState(initialIntro);
  const [endingDraft, setEndingDraft] = useState(initialEnding);
  const [version, setVersion] = useState(initialVersion);
  const [saveStatus, setSaveStatus] = useState<SaveStatus>("idle");
  // saveStatusRef mirrors saveStatus but is updated synchronously so callers can
  // read the latest value from async contexts without waiting for a re-render.
  const saveStatusRef = useRef<SaveStatus>("idle");
  // Incremented in save()'s finally when hasPendingRef is true; triggers the
  // useEffect below that fires the follow-up save AFTER React has re-rendered
  // (and versionRef has been updated from the completed save response).
  const [pendingSaveTick, setPendingSaveTick] = useState(0);

  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  // Reset sequence counters when the joke being edited changes so that any
  // in-flight save from a previous joke can never apply to the new one.
  const nextSeq = useRef(0);
  const latestSentSeq = useRef(0);
  // activeSaveCount counts concurrent in-flight save() calls (manual + autosave).
  // isSavingRef mirrors activeSaveCount > 0 as a plain bool for the autosave queue.
  const activeSaveCount = useRef(0);
  const isSavingRef = useRef(false);
  // hasPendingRef: an autosave was deferred because a save was already in-flight.
  const hasPendingRef = useRef(false);
  const debounceTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const savedBannerTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  // "last known server state" — used for dirty-check and discardChanges.
  const lastSavedIntroRef = useRef(initialIntro);
  const lastSavedEndingRef = useRef(initialEnding);

  useEffect(() => {
    nextSeq.current = 0;
    latestSentSeq.current = 0;
    activeSaveCount.current = 0;
    isSavingRef.current = false;
    hasPendingRef.current = false;
    if (debounceTimerRef.current !== null) {
      clearTimeout(debounceTimerRef.current);
      debounceTimerRef.current = null;
    }
    saveStatusRef.current = "idle";
    setSaveStatus("idle");
  }, [jokeId]);

  // Refs always hold the current draft/version so the save closure can capture
  // their values synchronously without needing them in useCallback deps.
  const introDraftRef = useRef(introDraft);
  const endingDraftRef = useRef(endingDraft);
  const versionRef = useRef(version);
  useLayoutEffect(() => { introDraftRef.current = introDraft; }, [introDraft]);
  useLayoutEffect(() => { endingDraftRef.current = endingDraft; }, [endingDraft]);
  useLayoutEffect(() => { versionRef.current = version; }, [version]);

  // Restore draft from sessionStorage when version becomes known (> 0, e.g.
  // after syncVersion is called by load()).  Draft for a different version is
  // intentionally ignored — the server already has newer content.
  useEffect(() => {
    if (version === 0) return;
    const saved = readDraft(jokeId, version);
    if (saved) {
      setIntroDraft(saved.introDraft);
      setEndingDraft(saved.endingDraft);
    }
  }, [jokeId, version]);

  // Persist draft on every change.  Skip when version is unknown (0) or when
  // the content matches the server baseline (clean state — no draft to store).
  useEffect(() => {
    if (versionRef.current === 0) return;
    if (introDraft === lastSavedIntroRef.current && endingDraft === lastSavedEndingRef.current) return;
    writeDraft(jokeId, versionRef.current, introDraft, endingDraft);
  }, [jokeId, introDraft, endingDraft]);

  const syncVersion = useCallback((v: number) => {
    versionRef.current = v;
    setVersion(v);
    saveStatusRef.current = "idle";
    setSaveStatus("idle");
  }, []);

  const syncContent = useCallback((intro: string, ending: string) => {
    lastSavedIntroRef.current = intro;
    lastSavedEndingRef.current = ending;
  }, []);

  // saveRef always points to the latest save() so the pending-save microtask
  // calls the right closure even if jokeId changed between renders.
  const saveRef = useRef<() => Promise<JokeDetail | null>>(null!);

  const save = useCallback(async (): Promise<JokeDetail | null> => {
    activeSaveCount.current++;
    isSavingRef.current = true;

    // Assign a monotonically increasing sequence number at the moment of sending.
    const seq = ++nextSeq.current;
    latestSentSeq.current = seq;

    // Snapshot mutable values before the first await.
    const sentIntro = introDraftRef.current;
    const sentEnding = endingDraftRef.current;
    const sentVersion = versionRef.current;

    saveStatusRef.current = "saving";
    setSaveStatus("saving");
    if (savedBannerTimerRef.current !== null) {
      clearTimeout(savedBannerTimerRef.current);
      savedBannerTimerRef.current = null;
    }

    try {
      const updated = await updateEditorFields(jokeId, sentIntro, sentEnding, sentVersion);

      if (!mounted.current) return null;

      // A newer save was sent while this one was in-flight — ignore this response
      // entirely. The newer save's callback will (or already did) apply its result.
      if (seq !== latestSentSeq.current) return null;

      const newIntro = introFromDetail(updated);
      const newEnding = endingFromDetail(updated);
      // Don't overwrite a draft the user edited after we sent this save.
      setIntroDraft((current) => (current === sentIntro ? newIntro : current));
      setEndingDraft((current) => (current === sentEnding ? newEnding : current));
      // Update versionRef synchronously so it is readable in async contexts
      // without waiting for a React re-render (the useEffect below is a secondary update).
      versionRef.current = updated.version;
      setVersion(updated.version);
      saveStatusRef.current = "saved";
      setSaveStatus("saved");

      // Advance the "last saved" baseline and clear the persisted draft.
      lastSavedIntroRef.current = newIntro;
      lastSavedEndingRef.current = newEnding;
      removeDraft(jokeId, sentVersion);

      // Auto-dismiss "Zapisano" banner after SAVED_BANNER_MS.
      savedBannerTimerRef.current = setTimeout(() => {
        savedBannerTimerRef.current = null;
        if (mounted.current) {
          saveStatusRef.current = "idle";
          setSaveStatus((s) => (s === "saved" ? "idle" : s));
        }
      }, SAVED_BANNER_MS);

      return updated;
    } catch (cause) {
      if (!mounted.current) return null;

      // Stale response — ignore completely, do not surface error or update state.
      if (seq !== latestSentSeq.current) return null;

      if (cause instanceof VersionConflictError) {
        saveStatusRef.current = "conflict";
        setSaveStatus("conflict");
      } else {
        saveStatusRef.current = "error";
        setSaveStatus("error");
      }
      throw cause;
    } finally {
      activeSaveCount.current--;
      if (activeSaveCount.current === 0 && mounted.current) {
        isSavingRef.current = false;
        // If a draft change arrived while we were saving, fire another autosave
        // now — but only if the content is still different from what we just saved.
        if (hasPendingRef.current) {
          hasPendingRef.current = false;
          const intro = introDraftRef.current;
          const ending = endingDraftRef.current;
          if (intro !== lastSavedIntroRef.current || ending !== lastSavedEndingRef.current) {
            // Use a state increment so the follow-up save fires in a useEffect,
            // i.e., AFTER React re-renders and versionRef is updated.
            setPendingSaveTick((t) => t + 1);
          }
        }
      }
    }
  }, [jokeId]);

  saveRef.current = save;

  // Fire the queued autosave after all state from the previous save has settled
  // (versionRef is current by the time this effect runs).
  useEffect(() => {
    if (pendingSaveTick === 0) return;
    void saveRef.current().catch(() => {
      // Error/conflict state is already recorded by save(); nothing further
      // to do here — this just prevents an unhandled rejection.
    });
  }, [pendingSaveTick]);

  // Autosave debounce: schedule a save 1.5 s after the last draft change.
  // The timer is reset on every change; on fire it re-checks dirty and the
  // in-flight state so no extra request is sent when the content is clean.
  useEffect(() => {
    if (debounceTimerRef.current !== null) clearTimeout(debounceTimerRef.current);

    debounceTimerRef.current = setTimeout(() => {
      debounceTimerRef.current = null;
      const isDirty =
        introDraftRef.current !== lastSavedIntroRef.current ||
        endingDraftRef.current !== lastSavedEndingRef.current;
      if (!isDirty) return;
      if (isSavingRef.current) {
        hasPendingRef.current = true;
        return;
      }
      void saveRef.current().catch(() => {
        // Error/conflict state is already recorded by save(); nothing further
        // to do here — this just prevents an unhandled rejection.
      });
    }, AUTOSAVE_DEBOUNCE_MS);

    return () => {
      if (debounceTimerRef.current !== null) {
        clearTimeout(debounceTimerRef.current);
        debounceTimerRef.current = null;
      }
    };
  }, [introDraft, endingDraft]);

  const flushPendingSave = useCallback(async () => {
    if (debounceTimerRef.current !== null) {
      clearTimeout(debounceTimerRef.current);
      debounceTimerRef.current = null;
    }
    const isDirty =
      introDraftRef.current !== lastSavedIntroRef.current ||
      endingDraftRef.current !== lastSavedEndingRef.current;
    if (!isDirty) return;
    try {
      await saveRef.current();
    } catch {
      // suppress: navigation must proceed even if the save fails
    }
  }, []);

  const discardChanges = useCallback(() => {
    if (debounceTimerRef.current !== null) {
      clearTimeout(debounceTimerRef.current);
      debounceTimerRef.current = null;
    }
    hasPendingRef.current = false;
    setIntroDraft(lastSavedIntroRef.current);
    setEndingDraft(lastSavedEndingRef.current);
    saveStatusRef.current = "idle";
    setSaveStatus("idle");
  }, []);

  const checkIsDirty = useCallback(() => {
    return introDraftRef.current !== lastSavedIntroRef.current ||
      endingDraftRef.current !== lastSavedEndingRef.current;
  }, []);

  return {
    introDraft,
    setIntroDraft,
    endingDraft,
    setEndingDraft,
    version,
    saveStatus,
    save,
    syncVersion,
    syncContent,
    flushPendingSave,
    discardChanges,
    versionRef,
    saveStatusRef,
    checkIsDirty,
  };
}
