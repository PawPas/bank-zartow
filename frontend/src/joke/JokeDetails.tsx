import { useCallback, useEffect, useRef, useState, type FormEvent, type RefObject } from "react";
import { ArrowLeft, MoreHorizontal } from "lucide-react";
import {
  addJokeTag,
  addPunchline,
  deleteJoke,
  deletePunchline,
  duplicateJoke,
  fetchJokeDetail,
  fetchJokeVersions,
  NotFoundError,
  removeJokeTag,
  restoreJokeVersion,
  saveJokeVersion,
  selectPunchline,
  UnauthorizedError,
  updateJokeStatus,
  VersionConflictError,
  type JokeDetail,
} from "../api/client.ts";
import { useJokeEditor, introFromDetail, endingFromDetail, type SaveStatus } from "./useJokeEditor.ts";
import JokeVersionHistory from "./JokeVersionHistory.tsx";
import AlternativesSection from "./AlternativesSection.tsx";
import AiProposalsSection from "./AiProposalsSection.tsx";
import useAiProposals from "./useAiProposals.ts";

interface JokeDetailsProps {
  jokeId: number;
  /** Back to the list via the back button or after a conflict resolution. */
  onBack: () => void;
  /** Called instead of onBack when the joke was deleted; receives the deleted ID
   *  so the caller can highlight the nearest remaining item on the list. */
  onDeletedBack?: (deletedId: number) => void;
  /** Called after a successful duplicate with the new joke's id so the caller
   *  can navigate directly to the copy. Falls back to onBack if not provided. */
  onOpenJoke?: (jokeId: number) => void;
  /** Called when a request returns 401 so App can show the login screen. */
  onSessionExpired: () => void;
  /** If provided, the hook's flushPendingSave is registered here so App can
   *  call it before switching the active tab (which unmounts this component). */
  flushRef?: RefObject<() => Promise<void>>;
}

/**
 * Joins the intro draft and a punchline for display-only preview purposes.
 *
 * Mirrors the backend's canonical `content = intro + ending` concatenation (no separator
 * assumed — the user is expected to type their own trailing/leading whitespace into the
 * editable fields) for the SAVED ending. An AI-proposed or Arena-selected alternate
 * punchline, however, is never typed by the user and its text never carries a leading
 * space by convention — concatenating it directly produced run-on text like
 * "...I co?Nic, ...". Insert exactly one space when neither side already has
 * trailing/leading whitespace, so the preview never shows a run-on join or a double space.
 */
function joinIntroAndPunchline(intro: string, punchline: string): string {
  if (intro === "" || punchline === "") {
    return intro + punchline;
  }
  const needsSpace = !/\s$/.test(intro) && !/^\s/.test(punchline);
  return needsSpace ? `${intro} ${punchline}` : intro + punchline;
}

const CONFLICT_MESSAGE =
  "Żart został w międzyczasie zmieniony. Odśwież dane i spróbuj ponownie.";

export { mechanismLabel } from "./GenerationControlSection.tsx";

function formatRelative(isoString: string): string {
  const diffMs = Date.now() - new Date(isoString).getTime();
  const s = Math.floor(diffMs / 1000);
  if (s < 60) return "przed chwilą";
  const m = Math.floor(s / 60);
  if (m < 60) return `${m} min temu`;
  const h = Math.floor(m / 60);
  if (h < 24) return `${h} godz. temu`;
  const d = Math.floor(h / 24);
  if (d === 1) return "wczoraj";
  if (d < 7) return `${d} dni temu`;
  const w = Math.floor(d / 7);
  if (w < 5) return `${w} tyg. temu`;
  const mo = Math.floor(d / 30);
  if (mo < 12) return `${mo} mies. temu`;
  const y = Math.floor(d / 365);
  return `${y} lat temu`;
}

/**
 * Details of a single joke with two-field content editing (Wstęp / Puenta
 * opcjonalnie, T-028), deletion, and management of alternate punchlines.
 * Every modifying call carries the version the view last saw; a 409 shows a
 * conflict message with an explicit refresh, so concurrent edits are never
 * overwritten silently.
 */
export default function JokeDetails({ jokeId, onBack, onDeletedBack, onOpenJoke, onSessionExpired, flushRef }: JokeDetailsProps) {
  const editor = useJokeEditor(jokeId, "", "", 0);
  const {
    introDraft, setIntroDraft,
    endingDraft, setEndingDraft,
    saveStatus, save, syncVersion,
    syncContent, flushPendingSave, discardChanges,
    versionRef: editorVersionRef, saveStatusRef: editorSaveStatusRef, checkIsDirty,
  } = editor;

  const [detail, setDetail] = useState<JokeDetail | null>(null);
  const [punchlineDraft, setPunchlineDraft] = useState("");
  const [notFound, setNotFound] = useState(false);
  const [loadFailed, setLoadFailed] = useState(false);
  const [conflict, setConflict] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const [busy, setBusy] = useState<"deleting" | "duplicating" | null>(null);
  const [menuOpen, setMenuOpen] = useState(false);
  const [showDeleteConfirm, setShowDeleteConfirm] = useState(false);
  const [busyPunchline, setBusyPunchline] = useState<"adding" | number | null>(null);
  const [deletingPunchlineId, setDeletingPunchlineId] = useState<number | null>(null);
  const [busyCandidate, setBusyCandidate] = useState<number | null>(null);
  const [statusBusy, setStatusBusy] = useState(false);
  const [tagDraft, setTagDraft] = useState("");
  const [busyTag, setBusyTag] = useState<"adding" | string | null>(null);
  const [undoVersionId, setUndoVersionId] = useState<number | null>(null);
  const [busySaveVersion, setBusySaveVersion] = useState(false);

  // Show the conflict banner whenever saveStatus flips to "conflict", regardless
  // of whether the save was a manual submit or an autosave — both routes must
  // surface the same visible comunicate, never fail silently.
  useEffect(() => {
    if (saveStatus === "conflict") {
      setConflict(true);
    }
  }, [saveStatus]);

  // Guards every async callback below: once this view unmounts (back to the
  // list, logout, expired session), a late response must neither touch state
  // nor navigate — onBack/onSessionExpired from a dead view would yank the
  // user out of whatever they are doing now.
  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      // Stream cleanup is handled by useAiProposals
    };
  }, []);

  const {
    streamStatus,
    streamError,
    proposals,
    ratings,
    currentGenerationId,
    allCandidates,
    fetchingAllCandidates,
    showAllCandidates,
    latestCandidates,
    elapsedSeconds,
    reconnectAttempt,
    currentStage,
    rankerOutcome,
    sortMode,
    setSortMode,
    genCandidateRatings,
    handleStartStream,
    handleRetryConnect,
    handleCancelStream,
    handleRateProposal,
    handleRateGenerationCandidate,
    handleShowAllCandidates,
    handleDismissCandidate,
    invalidateStream,
  } = useAiProposals(jokeId, {
    mounted,
    onSessionExpired,
    editorSaveStatusRef,
    editorVersionRef,
    checkIsDirty,
    flushPendingSave,
    onConflict: () => setConflict(true),
    detailExists: detail !== null,
  });

  // Register flushPendingSave with the parent so it can call it before a tab
  // switch that would unmount this component (tab buttons live in App.tsx).
  useEffect(() => {
    if (flushRef) {
      flushRef.current = flushPendingSave;
    }
  }, [flushRef, flushPendingSave]);

  async function handleBack() {
    await flushPendingSave();
    onBack();
  }

  // Monotonic token for reads: a GET response (success or failure) is applied
  // only if no newer read and no save/delete started after it.
  const readEpoch = useRef(0);

  // Track latest draft values in refs so load() can compare without being
  // re-created on every keystroke (setIntroDraft/setEndingDraft are stable).
  const introDraftRef = useRef("");
  const endingDraftRef = useRef("");
  useEffect(() => { introDraftRef.current = introDraft; }, [introDraft]);
  useEffect(() => { endingDraftRef.current = endingDraft; }, [endingDraft]);

  const load = useCallback(async () => {
    const epoch = ++readEpoch.current;
    const introAtStart = introDraftRef.current;
    const endingAtStart = endingDraftRef.current;
    try {
      const loaded = await fetchJokeDetail(jokeId);
      if (!mounted.current || epoch !== readEpoch.current) {
        return;
      }
      setDetail(loaded);
      // Replace only drafts untouched since this refresh started; typing done
      // while the GET was on the wire is never erased. The refreshed version is
      // taken either way, so the next save sends it.
      const newIntro = introFromDetail(loaded);
      const newEnding = endingFromDetail(loaded);
      setIntroDraft((current) => (current === introAtStart ? newIntro : current));
      setEndingDraft((current) => (current === endingAtStart ? newEnding : current));
      syncVersion(loaded.version);
      syncContent(newIntro, newEnding);
      setConflict(false);
      setActionError(null);
    } catch (cause) {
      if (!mounted.current || epoch !== readEpoch.current) {
        return;
      }
      if (cause instanceof UnauthorizedError) {
        onSessionExpired();
        return;
      }
      if (cause instanceof NotFoundError) {
        setNotFound(true);
        return;
      }
      setLoadFailed(true);
    }
  }, [jokeId, onSessionExpired, setIntroDraft, setEndingDraft, syncVersion, syncContent]);

  useEffect(() => {
    void load();
  }, [load]);

  function handleModifyError(cause: unknown) {
    if (cause instanceof UnauthorizedError) {
      onSessionExpired();
      return;
    }
    if (cause instanceof NotFoundError) {
      setNotFound(true);
      return;
    }
    if (cause instanceof VersionConflictError) {
      setConflict(true);
      return;
    }
    setActionError("Nie udało się zapisać zmian. Spróbuj ponownie.");
  }

  async function handleSave(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (detail === null || introDraft.trim() === "") {
      return;
    }
    setActionError(null);
    // Any read still in flight is stale from now on.
    readEpoch.current += 1;
    // Always invalidate the stream: split boundary may have changed.
    invalidateStream();
    try {
      const updated = await save();
      if (!mounted.current || updated === null) {
        return;
      }
      setDetail(updated);
      // Cancel any stream started while PUT was in-flight — proposals are stale.
      invalidateStream();
    } catch (cause) {
      if (!mounted.current) {
        return;
      }
      handleModifyError(cause);
    }
  }

  async function handleSaveVersion() {
    if (detail === null || busySaveVersion) return;
    setActionError(null);
    setBusySaveVersion(true);
    try {
      await saveJokeVersion(jokeId, editorVersionRef.current);
    } catch (cause) {
      if (!mounted.current) return;
      handleModifyError(cause);
    } finally {
      if (mounted.current) setBusySaveVersion(false);
    }
  }

  function handleCopyText() {
    if (detail === null) return;
    const selectedAlt = detail.punchlines.find((p) => p.selected) ?? null;
    const text =
      endingDraft !== "" && selectedAlt !== null
        ? joinIntroAndPunchline(introDraft, selectedAlt.content)
        : introDraft + endingDraft;
    void navigator.clipboard.writeText(text);
    setMenuOpen(false);
  }

  async function handleDuplicate() {
    if (detail === null) return;
    setActionError(null);
    setMenuOpen(false);
    setBusy("duplicating");
    try {
      const newDetail = await duplicateJoke(jokeId);
      if (!mounted.current) return;
      if (onOpenJoke) {
        onOpenJoke(newDetail.id);
      } else {
        onBack();
      }
    } catch (cause) {
      if (!mounted.current) return;
      handleModifyError(cause);
    } finally {
      if (mounted.current) setBusy(null);
    }
  }

  async function handleDelete() {
    if (detail === null) {
      return;
    }
    setActionError(null);
    setBusy("deleting");
    readEpoch.current += 1;
    try {
      await deleteJoke(jokeId, detail.version);
      if (!mounted.current) {
        return;
      }
      if (onDeletedBack) {
        onDeletedBack(jokeId);
      } else {
        onBack();
      }
    } catch (cause) {
      if (!mounted.current) {
        return;
      }
      handleModifyError(cause);
    } finally {
      if (mounted.current) {
        setBusy(null);
      }
    }
  }

  async function handleStatusChange(newStatus: string) {
    if (detail === null || statusBusy) return;
    setStatusBusy(true);
    setActionError(null);
    readEpoch.current += 1;
    try {
      const updated = await updateJokeStatus(jokeId, newStatus, detail.version);
      if (!mounted.current) return;
      setDetail(updated);
      syncVersion(updated.version);
    } catch (cause) {
      if (!mounted.current) return;
      handleModifyError(cause);
    } finally {
      if (mounted.current) {
        setStatusBusy(false);
      }
    }
  }

  async function handleAddTag(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (detail === null || tagDraft.trim() === "") {
      return;
    }
    setActionError(null);
    setBusyTag("adding");
    readEpoch.current += 1;
    const sentDraft = tagDraft;
    try {
      const updated = await addJokeTag(jokeId, sentDraft, detail.version);
      if (!mounted.current) return;
      setDetail(updated);
      syncVersion(updated.version);
      setTagDraft((current) => (current === sentDraft ? "" : current));
    } catch (cause) {
      if (!mounted.current) return;
      handleModifyError(cause);
    } finally {
      if (mounted.current) setBusyTag(null);
    }
  }

  async function handleRemoveTag(tagName: string) {
    if (detail === null) return;
    setActionError(null);
    setBusyTag(tagName);
    readEpoch.current += 1;
    try {
      const updated = await removeJokeTag(jokeId, tagName, detail.version);
      if (!mounted.current) return;
      setDetail(updated);
      syncVersion(updated.version);
    } catch (cause) {
      if (!mounted.current) return;
      handleModifyError(cause);
    } finally {
      if (mounted.current) setBusyTag(null);
    }
  }

  async function handleAddPunchline(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (detail === null || punchlineDraft.trim() === "") {
      return;
    }
    setActionError(null);
    setBusyPunchline("adding");
    readEpoch.current += 1;
    const sentDraft = punchlineDraft;
    try {
      const updated = await addPunchline(jokeId, sentDraft, detail.version);
      if (!mounted.current) {
        return;
      }
      setDetail(updated);
      setPunchlineDraft((current) => (current === sentDraft ? "" : current));
    } catch (cause) {
      if (!mounted.current) {
        return;
      }
      handleModifyError(cause);
    } finally {
      if (mounted.current) {
        setBusyPunchline(null);
      }
    }
  }

  async function handleSelectPunchline(punchlineId: number) {
    if (detail === null) {
      return;
    }
    setActionError(null);
    setUndoVersionId(null);

    if (editorSaveStatusRef.current === "conflict" || editorSaveStatusRef.current === "error") {
      return;
    }
    if (checkIsDirty() || editorSaveStatusRef.current === "saving") {
      await flushPendingSave();
      if (!mounted.current) return;
      const postFlushStatus = editorSaveStatusRef.current as SaveStatus;
      if (postFlushStatus === "conflict" || postFlushStatus === "error") {
        return;
      }
    }

    setBusyPunchline(punchlineId);
    readEpoch.current += 1;
    try {
      const updated = await selectPunchline(jokeId, punchlineId, editorVersionRef.current);
      if (!mounted.current) {
        return;
      }
      setDetail(updated);
      const newIntro = introFromDetail(updated);
      const newEnding = endingFromDetail(updated);
      setIntroDraft(newIntro);
      setEndingDraft(newEnding);
      syncVersion(updated.version);
      syncContent(newIntro, newEnding);
      try {
        const versionsPage = await fetchJokeVersions(jokeId, 0, 1);
        if (!mounted.current) return;
        if (versionsPage.items.length > 0) {
          setUndoVersionId(versionsPage.items[0].id);
        }
      } catch {
        // undo banner simply won't appear
      }
    } catch (cause) {
      if (!mounted.current) {
        return;
      }
      handleModifyError(cause);
    } finally {
      if (mounted.current) {
        setBusyPunchline(null);
      }
    }
  }

  async function handleDeletePunchline(punchlineId: number) {
    if (detail === null) {
      return;
    }
    if (!window.confirm("Usunąć tę puentę?")) {
      return;
    }
    setActionError(null);
    setDeletingPunchlineId(punchlineId);
    readEpoch.current += 1;
    try {
      const updated = await deletePunchline(jokeId, punchlineId, detail.version);
      if (!mounted.current) {
        return;
      }
      setDetail(updated);
    } catch (cause) {
      if (!mounted.current) {
        return;
      }
      handleModifyError(cause);
    } finally {
      if (mounted.current) {
        setDeletingPunchlineId(null);
      }
    }
  }

  async function handlePromoteCandidate(candidateId: number, candidateText: string) {
    if (detail === null) return;
    setActionError(null);
    setUndoVersionId(null);

    if (editorSaveStatusRef.current === "conflict" || editorSaveStatusRef.current === "error") {
      return;
    }
    if (checkIsDirty() || editorSaveStatusRef.current === "saving") {
      await flushPendingSave();
      if (!mounted.current) return;
      const postFlushStatus = editorSaveStatusRef.current as SaveStatus;
      if (postFlushStatus === "conflict" || postFlushStatus === "error") {
        return;
      }
    }

    setBusyCandidate(candidateId);
    readEpoch.current += 1;
    const existingIds = new Set(detail.punchlines.map((p) => p.id));
    try {
      const addedDetail = await addPunchline(jokeId, candidateText, editorVersionRef.current, candidateId);
      if (!mounted.current) return;
      const newPunchline = addedDetail.punchlines.find((p) => !existingIds.has(p.id));
      if (!newPunchline) {
        setActionError("Nie udało się dodać puenty. Spróbuj ponownie.");
        return;
      }
      const selectedDetail = await selectPunchline(jokeId, newPunchline.id, addedDetail.version);
      if (!mounted.current) return;
      setDetail(selectedDetail);
      const newIntro = introFromDetail(selectedDetail);
      const newEnding = endingFromDetail(selectedDetail);
      setIntroDraft(newIntro);
      setEndingDraft(newEnding);
      syncVersion(selectedDetail.version);
      syncContent(newIntro, newEnding);
      try {
        const versionsPage = await fetchJokeVersions(jokeId, 0, 1);
        if (!mounted.current) return;
        if (versionsPage.items.length > 0) {
          setUndoVersionId(versionsPage.items[0].id);
        }
      } catch {
        // undo banner simply won't appear
      }
    } catch (cause) {
      if (!mounted.current) return;
      handleModifyError(cause);
    } finally {
      if (mounted.current) setBusyCandidate(null);
    }
  }

  async function handleRestoreVersion(versionId: number) {
    setUndoVersionId(null);
    setActionError(null);

    if (editorSaveStatusRef.current === "conflict" || editorSaveStatusRef.current === "error") {
      return;
    }
    if (checkIsDirty() || editorSaveStatusRef.current === "saving") {
      await flushPendingSave();
      if (!mounted.current) return;
      const postFlushStatus = editorSaveStatusRef.current as SaveStatus;
      if (postFlushStatus === "conflict" || postFlushStatus === "error") {
        return;
      }
    }

    readEpoch.current += 1;
    try {
      const updated = await restoreJokeVersion(jokeId, versionId, editorVersionRef.current);
      if (!mounted.current) return;
      setDetail(updated);
      const newIntro = introFromDetail(updated);
      const newEnding = endingFromDetail(updated);
      setIntroDraft(newIntro);
      setEndingDraft(newEnding);
      syncVersion(updated.version);
      syncContent(newIntro, newEnding);
    } catch (cause) {
      if (!mounted.current) return;
      handleModifyError(cause);
    }
  }

  if (notFound) {
    return (
      <section className="joke-details">
        <div className="detail-state">
          <p className="joke-error" role="alert">
            Ten żart już nie istnieje.
          </p>
          <button type="button" onClick={onBack}>
            Wróć
          </button>
        </div>
      </section>
    );
  }

  if (loadFailed) {
    return (
      <section className="joke-details">
        <div className="detail-state">
          <p className="joke-error" role="alert">
            Nie udało się wczytać żartu.
          </p>
          <button type="button" onClick={onBack}>
            Wróć
          </button>
        </div>
      </section>
    );
  }

  if (detail === null) {
    return (
      <section className="joke-details">
        <div className="detail-state">
          <p>Ładowanie żartu…</p>
        </div>
      </section>
    );
  }

  const anyBusy = busy !== null || busyPunchline !== null || deletingPunchlineId !== null || saveStatus === "saving";
  const selectedAlt = detail.punchlines.find((p) => p.selected) ?? null;

  return (
    <section className="joke-details">
      {/* Header */}
      <header className="detail-header">
        <button
          type="button"
          className="detail-back"
          aria-label="Wróć"
          onClick={() => void handleBack()}
          disabled={anyBusy}
        >
          <ArrowLeft size={22} aria-hidden="true" />
        </button>
        <h2 className="detail-title">Żart</h2>
        <div className="detail-menu-container">
          <button
            type="button"
            className="detail-menu-btn"
            aria-label="Opcje"
            aria-expanded={menuOpen}
            aria-haspopup="menu"
            onClick={() => setMenuOpen((v) => !v)}
            disabled={anyBusy}
          >
            <MoreHorizontal size={22} aria-hidden="true" />
          </button>
          {menuOpen && (
            <>
              <div className="detail-menu-backdrop" onClick={() => setMenuOpen(false)} />
              <div role="menu" className="detail-menu-dropdown">
                <button
                  type="button"
                  role="menuitem"
                  className="detail-menu-item"
                  onClick={handleCopyText}
                >
                  Kopiuj tekst
                </button>
                <button
                  type="button"
                  role="menuitem"
                  className="detail-menu-item"
                  onClick={() => void handleDuplicate()}
                >
                  Duplikuj
                </button>
                <button
                  type="button"
                  role="menuitem"
                  className="detail-menu-item detail-menu-item--danger"
                  onClick={() => { setMenuOpen(false); setShowDeleteConfirm(true); }}
                >
                  Usuń
                </button>
              </div>
            </>
          )}
        </div>
      </header>

      {/* Delete confirmation dialog */}
      {showDeleteConfirm && (
        <div className="delete-confirm-overlay">
          <div
            role="dialog"
            aria-modal="true"
            aria-label="Potwierdzenie usunięcia"
            className="delete-confirm-dialog"
          >
            <p className="delete-confirm-text">Na pewno usunąć ten żart?</p>
            <div className="delete-confirm-actions">
              <button
                type="button"
                className="delete-confirm-btn delete-confirm-btn--danger"
                onClick={() => { setShowDeleteConfirm(false); void handleDelete(); }}
                disabled={busy === "deleting"}
              >
                {busy === "deleting" ? "Usuwanie…" : "Usuń"}
              </button>
              <button
                type="button"
                className="delete-confirm-btn"
                onClick={() => setShowDeleteConfirm(false)}
                disabled={busy === "deleting"}
              >
                Anuluj
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Conflict banner */}
      {conflict && (
        <div className="joke-conflict" role="alert">
          <p className="joke-error">{CONFLICT_MESSAGE}</p>
          <button
            type="button"
            className="conflict-refresh-btn"
            onClick={() => void load()}
          >
            Odśwież
          </button>
        </div>
      )}

      {/* Undo banner after punchline change */}
      {undoVersionId !== null && (
        <div className="undo-banner" role="status">
          <span className="undo-banner-text">Zmieniono puentę.</span>
          <button
            type="button"
            className="undo-banner-btn"
            onClick={() => {
              const id = undoVersionId;
              setUndoVersionId(null);
              void handleRestoreVersion(id);
            }}
          >
            Cofnij
          </button>
        </div>
      )}

      {/* Action error */}
      {actionError && (
        <p className="detail-error" role="alert">
          {actionError}
        </p>
      )}

      {/* Edit form */}
      <form
        id="joke-edit-form"
        className="joke-edit"
        onSubmit={handleSave}
        aria-label="Edycja żartu"
      >
        <div className="field-group">
          <label htmlFor="joke-detail-intro" className="field-label">
            Wstęp
          </label>
          <textarea
            id="joke-detail-intro"
            name="intro"
            rows={4}
            className="field-textarea"
            value={introDraft}
            onChange={(event) => setIntroDraft(event.target.value)}
          />
        </div>

        <div className="field-group">
          <label htmlFor="joke-detail-ending" className="field-label">
            Puenta (opcjonalnie)
          </label>
          <textarea
            id="joke-detail-ending"
            name="ending"
            rows={2}
            className="field-textarea"
            placeholder="Puste = brak podziału"
            value={endingDraft}
            onChange={(event) => setEndingDraft(event.target.value)}
          />
        </div>

        <p className="joke-dates">
          Utworzono {formatRelative(detail.createdAt)} · edytowano {formatRelative(detail.updatedAt)}
        </p>
      </form>

      {/* Manual version save */}
      <div className="save-version-row">
        <button
          type="button"
          className="save-version-btn"
          onClick={() => void handleSaveVersion()}
          disabled={anyBusy || busySaveVersion}
        >
          {busySaveVersion ? "Zapisywanie wersji…" : "Zapisz wersję"}
        </button>
      </div>

      {/* Status selector */}
      <div className="status-row">
        <label htmlFor="joke-status" className="field-label">Status</label>
        <select
          id="joke-status"
          value={detail.status}
          onChange={(event) => void handleStatusChange(event.target.value)}
          disabled={anyBusy || statusBusy}
        >
          <option value="pomysl">Pomysł</option>
          <option value="do_poprawy">Do poprawy</option>
          <option value="gotowy">Gotowy</option>
          <option value="opublikowany">Opublikowany</option>
        </select>
      </div>

      {/* Tags */}
      <section className="tag-section" aria-label="Tagi">
        <div className="section-header">
          <h2 className="section-h2">Tagi</h2>
          {detail.tags.length > 0 && (
            <span className="section-count">{detail.tags.length}</span>
          )}
        </div>
        {detail.tags.length > 0 && (
          <ul className="tag-list">
            {detail.tags.map((tag) => (
              <li key={tag} className="tag-item">
                <span className="tag-badge">{tag}</span>
                <button
                  type="button"
                  className="tag-remove-btn"
                  aria-label={`Usuń tag ${tag}`}
                  onClick={() => void handleRemoveTag(tag)}
                  disabled={anyBusy || busyTag !== null}
                >
                  {busyTag === tag ? "…" : "Usuń"}
                </button>
              </li>
            ))}
          </ul>
        )}
        <form onSubmit={handleAddTag} aria-label="Nowy tag">
          <div className="tag-add-row">
            <label htmlFor="tag-new-name" className="sr-only">
              Nowy tag
            </label>
            <input
              id="tag-new-name"
              type="text"
              className="tag-add-input"
              value={tagDraft}
              onChange={(event) => setTagDraft(event.target.value)}
              disabled={anyBusy || busyTag !== null}
              placeholder="Nowy tag…"
            />
            <button
              type="submit"
              className="tag-add-btn"
              disabled={anyBusy || busyTag !== null}
            >
              {busyTag === "adding" ? "Dodawanie…" : "Dodaj tag"}
            </button>
          </div>
        </form>
      </section>

      {/* Split preview */}
      {endingDraft !== "" && selectedAlt !== null && (
        <section className="split-preview" aria-label="Podgląd z wybraną puentą">
          <h3>Podgląd z wybraną puentą</h3>
          <p>{joinIntroAndPunchline(introDraft, selectedAlt.content)}</p>
        </section>
      )}

      {/* Punchlines */}
      <AlternativesSection
        punchlines={detail.punchlines}
        anyBusy={anyBusy}
        busyPunchline={busyPunchline}
        deletingPunchlineId={deletingPunchlineId}
        punchlineDraft={punchlineDraft}
        setPunchlineDraft={setPunchlineDraft}
        onSelectPunchline={handleSelectPunchline}
        onDeletePunchline={handleDeletePunchline}
        onAddPunchline={handleAddPunchline}
      />

      <AiProposalsSection
        endingDraft={endingDraft}
        streamStatus={streamStatus}
        streamError={streamError}
        currentGenerationId={currentGenerationId}
        proposals={proposals}
        currentStage={currentStage}
        elapsedSeconds={elapsedSeconds}
        reconnectAttempt={reconnectAttempt}
        rankerOutcome={rankerOutcome}
        sortMode={sortMode}
        setSortMode={setSortMode}
        allCandidates={allCandidates}
        fetchingAllCandidates={fetchingAllCandidates}
        showAllCandidates={showAllCandidates}
        latestCandidates={latestCandidates}
        ratings={ratings}
        genCandidateRatings={genCandidateRatings}
        busyCandidate={busyCandidate}
        onStartStream={handleStartStream}
        onRetryConnect={handleRetryConnect}
        onCancelStream={handleCancelStream}
        onShowAllCandidates={handleShowAllCandidates}
        onRateProposal={handleRateProposal}
        onDismissCandidate={handleDismissCandidate}
        onPromoteCandidate={handlePromoteCandidate}
        onRateGenerationCandidate={handleRateGenerationCandidate}
      />

      {/* Version history */}
      <JokeVersionHistory
        jokeId={jokeId}
        onRestoreRequested={handleRestoreVersion}
      />

      {/* Sticky save bar */}
      <div className="save-bar">
        <span className="save-status">
          {saveStatus === "saving" && "Zapisywanie…"}
          {saveStatus === "saved" && "Zapisano"}
          {saveStatus === "error" && (
            <>
              <span>Błąd zapisu.</span>
              <button
                type="button"
                className="save-retry-btn"
                onClick={() => void save()}
              >
                Ponów
              </button>
              <button
                type="button"
                className="save-discard-btn"
                onClick={discardChanges}
              >
                Odrzuć zmiany
              </button>
            </>
          )}
        </span>
        <button
          type="submit"
          form="joke-edit-form"
          className="save-btn"
          disabled={anyBusy}
        >
          Zapisz
        </button>
      </div>
    </section>
  );
}
