import { useCallback, useEffect, useRef, useState } from "react";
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
  useEffect(() => {
    nextSeq.current = 0;
    latestSentSeq.current = 0;
    setSaveStatus("idle");
  }, [jokeId]);

  // Refs always hold the current draft/version so the save closure can capture
  // their values synchronously without needing them in useCallback deps.
  const introDraftRef = useRef(introDraft);
  const endingDraftRef = useRef(endingDraft);
  const versionRef = useRef(version);
  useEffect(() => {
    introDraftRef.current = introDraft;
  }, [introDraft]);
  useEffect(() => {
    endingDraftRef.current = endingDraft;
  }, [endingDraft]);
  useEffect(() => {
    versionRef.current = version;
  }, [version]);

  const syncVersion = useCallback((v: number) => {
    setVersion(v);
    setSaveStatus("idle");
  }, []);

  const save = useCallback(async (): Promise<JokeDetail | null> => {
    // Assign a monotonically increasing sequence number at the moment of sending.
    const seq = ++nextSeq.current;
    latestSentSeq.current = seq;

    // Snapshot mutable values before the first await.
    const sentIntro = introDraftRef.current;
    const sentEnding = endingDraftRef.current;
    const sentVersion = versionRef.current;

    setSaveStatus("saving");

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
      setVersion(updated.version);
      setSaveStatus("saved");
      return updated;
    } catch (cause) {
      if (!mounted.current) return null;

      // Stale response — ignore completely, do not surface error or update state.
      if (seq !== latestSentSeq.current) return null;

      if (cause instanceof VersionConflictError) {
        setSaveStatus("conflict");
      } else {
        setSaveStatus("error");
      }
      throw cause;
    }
  }, [jokeId]);

  return {
    introDraft,
    setIntroDraft,
    endingDraft,
    setEndingDraft,
    version,
    saveStatus,
    save,
    syncVersion,
  };
}
