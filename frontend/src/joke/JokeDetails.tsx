import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import {
  addPunchline,
  clearSplit,
  deleteJoke,
  fetchJokeDetail,
  NotFoundError,
  selectPunchline,
  setSplit,
  streamAlternateEndings,
  UnauthorizedError,
  updateJoke,
  VersionConflictError,
  type JokeDetail,
} from "../api/client.ts";

interface JokeDetailsProps {
  jokeId: number;
  /** Back to the list — also after a successful delete. */
  onBack: () => void;
  /** Called when a request returns 401 so App can show the login screen. */
  onSessionExpired: () => void;
}

const CONFLICT_MESSAGE =
  "Żart został w międzyczasie zmieniony. Odśwież dane i spróbuj ponownie.";

type StreamStatus = "idle" | "streaming" | "done" | "error";

function sseErrorToPolish(errorType: string): string {
  switch (errorType) {
    case "timeout":
      return "Przekroczono czas oczekiwania na propozycje.";
    case "limitExceeded":
      return "Osiągnięto limit propozycji.";
    case "proposalTooLong":
      return "Propozycja przekracza dozwoloną długość.";
    case "sourceFailed":
    default:
      return "Błąd generowania propozycji. Spróbuj ponownie.";
  }
}

/** Converts a UTF-16 code-unit offset to a Unicode code-point count (D-27-3). */
function utf16ToCodePoints(str: string, utf16Offset: number): number {
  let count = 0;
  let i = 0;
  while (i < utf16Offset && i < str.length) {
    const cp = str.codePointAt(i)!;
    count++;
    i += cp > 0xffff ? 2 : 1;
  }
  return count;
}

/** Converts a Unicode code-point count to a UTF-16 code-unit offset (D-27-3). */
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

/**
 * Details of a single joke with in-place content editing, deletion,
 * optional split boundary setting (T-027), and management of alternate
 * punchlines (mobile-first, Polish texts). Every modifying call carries
 * the version the view last saw; a 409 shows a conflict message with an
 * explicit refresh, so concurrent edits are never overwritten silently.
 */
export default function JokeDetails({ jokeId, onBack, onSessionExpired }: JokeDetailsProps) {
  const [detail, setDetail] = useState<JokeDetail | null>(null);
  const [draft, setDraft] = useState("");
  const [punchlineDraft, setPunchlineDraft] = useState("");
  const [notFound, setNotFound] = useState(false);
  const [loadFailed, setLoadFailed] = useState(false);
  const [conflict, setConflict] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const [busy, setBusy] = useState<"saving" | "deleting" | null>(null);
  const [busyPunchline, setBusyPunchline] = useState<"adding" | number | null>(null);
  const [busySplit, setBusySplit] = useState<"setting" | "clearing" | null>(null);

  // Split picker state
  const [splitMode, setSplitMode] = useState(false);
  const [splitSelectionStart, setSplitSelectionStart] = useState<number | null>(null);

  // SSE stream state — independent of busyPunchline so proposal saves
  // don't block the punchline-add form or the main editing area.
  const [streamStatus, setStreamStatus] = useState<StreamStatus>("idle");
  const [streamError, setStreamError] = useState<string | null>(null);
  const [proposals, setProposals] = useState<string[]>([]);
  const [savingProposalSet, setSavingProposalSet] = useState<ReadonlySet<number>>(new Set());
  const [savedProposalSet, setSavedProposalSet] = useState<ReadonlySet<number>>(new Set());
  const streamAbort = useRef<AbortController | null>(null);
  const streamEpoch = useRef(0);

  // Guards every async callback below: once this view unmounts (back to the
  // list, logout, expired session), a late response must neither touch state
  // nor navigate — onBack/onSessionExpired from a dead view would yank the
  // user out of whatever they are doing now.
  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      // Abort any in-flight stream so it doesn't call back into an unmounted view.
      streamAbort.current?.abort();
    };
  }, []);

  // When the viewed joke changes, stale stream events and proposals belong to
  // the previous joke and must not appear on the new one.
  useEffect(() => {
    streamAbort.current?.abort();
    streamEpoch.current++;
    setStreamStatus("idle");
    setStreamError(null);
    setProposals([]);
    setSavingProposalSet(new Set());
    setSavedProposalSet(new Set());
  }, [jokeId]);

  // Monotonic token for reads: a GET response (success or failure) is applied
  // only if no newer read and no save/delete started after it.
  const readEpoch = useRef(0);

  // Latest committed draft, so a refresh can tell whether the user typed while
  // it was in flight without re-creating `load` on every keystroke.
  const draftRef = useRef("");
  useEffect(() => {
    draftRef.current = draft;
  }, [draft]);

  function invalidateStream() {
    streamEpoch.current++;
    streamAbort.current?.abort();
    setStreamStatus("idle");
    setStreamError(null);
    setProposals([]);
    setSavedProposalSet(new Set());
    setSavingProposalSet(new Set());
  }

  const load = useCallback(async () => {
    const epoch = ++readEpoch.current;
    const draftAtStart = draftRef.current;
    try {
      const loaded = await fetchJokeDetail(jokeId);
      if (!mounted.current || epoch !== readEpoch.current) {
        return;
      }
      setDetail(loaded);
      // Replace only a draft untouched since this refresh started; typing done
      // while the GET was on the wire is never erased. The refreshed version is
      // taken either way, so the next save sends it.
      setDraft((current) => (current === draftAtStart ? loaded.content : current));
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
  }, [jokeId, onSessionExpired]);

  useEffect(() => {
    void load();
  }, [load]);

  async function handleStartStream() {
    if (detail === null) return;
    // Abort any current stream and start fresh.
    streamAbort.current?.abort();
    const abort = new AbortController();
    streamAbort.current = abort;
    const epoch = ++streamEpoch.current;

    setStreamStatus("streaming");
    setStreamError(null);
    setProposals([]);
    setSavedProposalSet(new Set());

    try {
      await streamAlternateEndings(
        jokeId,
        {
          onProposal(text) {
            if (!mounted.current || streamEpoch.current !== epoch) return;
            setProposals((prev) => [...prev, text]);
          },
          onSseError(errorType) {
            if (!mounted.current || streamEpoch.current !== epoch) return;
            setStreamStatus("error");
            setStreamError(sseErrorToPolish(errorType));
          },
          onEnd() {
            if (!mounted.current || streamEpoch.current !== epoch) return;
            setStreamStatus("done");
          },
        },
        abort.signal,
      );
    } catch (cause) {
      if (!mounted.current || streamEpoch.current !== epoch) return;
      if (cause instanceof Error && cause.name === "AbortError") {
        // User-initiated cancel or unmount cleanup: go back to idle without
        // clearing proposals the user may still want to save.
        setStreamStatus("idle");
        return;
      }
      if (cause instanceof UnauthorizedError) {
        onSessionExpired();
        return;
      }
      setStreamStatus("error");
      setStreamError("Błąd sieci. Spróbuj ponownie.");
    }
  }

  function handleCancelStream() {
    // Increment epoch first so any in-flight callbacks from the cancelled
    // generation are ignored even before the AbortError fires asynchronously.
    streamEpoch.current++;
    streamAbort.current?.abort();
    setStreamStatus("idle");
  }

  async function handleSaveProposal(idx: number) {
    if (detail === null || savingProposalSet.has(idx)) return;
    setActionError(null);
    setSavingProposalSet((prev) => new Set([...prev, idx]));
    // Invalidate any in-flight GET so it doesn't roll back the version the
    // POST is about to bump.
    readEpoch.current += 1;
    try {
      const updated = await addPunchline(jokeId, proposals[idx], detail.version);
      if (!mounted.current) return;
      setDetail(updated);
      setSavedProposalSet((prev) => new Set([...prev, idx]));
    } catch (cause) {
      if (!mounted.current) return;
      handleModifyError(cause);
    } finally {
      if (mounted.current) {
        setSavingProposalSet((prev) => {
          const next = new Set(prev);
          next.delete(idx);
          return next;
        });
      }
    }
  }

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
    if (detail === null || draft.trim() === "") {
      return;
    }
    setActionError(null);
    setBusy("saving");
    // Any read still in flight is stale from now on.
    readEpoch.current += 1;
    const sentContent = draft;
    const hadSplit = detail.punchlineStart !== null;
    try {
      const updated = await updateJoke(jokeId, sentContent, detail.version);
      if (!mounted.current) {
        return;
      }
      setDetail(updated);
      setDraft((current) => (current === sentContent ? updated.content : current));
      // D-27-1: content save clears the split on the backend; invalidate the
      // stale stream whose proposals were based on the old split boundary.
      if (hadSplit) {
        invalidateStream();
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
      onBack();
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
    setBusyPunchline(punchlineId);
    readEpoch.current += 1;
    try {
      const updated = await selectPunchline(jokeId, punchlineId, detail.version);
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
        setBusyPunchline(null);
      }
    }
  }

  async function handleConfirmSplit() {
    if (detail === null || splitSelectionStart === null) return;
    setActionError(null);
    setBusySplit("setting");
    readEpoch.current += 1;
    invalidateStream();
    try {
      const updated = await setSplit(jokeId, splitSelectionStart, detail.version);
      if (!mounted.current) return;
      setDetail(updated);
      setSplitMode(false);
      setSplitSelectionStart(null);
    } catch (cause) {
      if (!mounted.current) return;
      handleModifyError(cause);
    } finally {
      if (mounted.current) setBusySplit(null);
    }
  }

  async function handleClearSplit() {
    if (detail === null) return;
    setActionError(null);
    setBusySplit("clearing");
    readEpoch.current += 1;
    invalidateStream();
    try {
      const updated = await clearSplit(jokeId, detail.version);
      if (!mounted.current) return;
      setDetail(updated);
    } catch (cause) {
      if (!mounted.current) return;
      handleModifyError(cause);
    } finally {
      if (mounted.current) setBusySplit(null);
    }
  }

  if (notFound) {
    return (
      <section className="joke-details">
        <p className="joke-error" role="alert">
          Ten żart już nie istnieje.
        </p>
        <button type="button" onClick={onBack}>
          Wróć
        </button>
      </section>
    );
  }

  if (loadFailed) {
    return (
      <section className="joke-details">
        <p className="joke-error" role="alert">
          Nie udało się wczytać żartu.
        </p>
        <button type="button" onClick={onBack}>
          Wróć
        </button>
      </section>
    );
  }

  if (detail === null) {
    return (
      <section className="joke-details">
        <p>Ładowanie żartu…</p>
      </section>
    );
  }

  const anyBusy = busy !== null || busyPunchline !== null || busySplit !== null;
  const selectedAlt = detail.punchlines.find((p) => p.selected) ?? null;
  const contentCodePoints = utf16ToCodePoints(detail.content, detail.content.length);
  const draftMatchesContent = draft === detail.content;

  // Active code-point offset for preview: picker selection (in split mode) or
  // the stored split boundary (outside split mode).
  const activeSplitCp = splitMode ? splitSelectionStart : detail.punchlineStart;
  const splitIntro =
    activeSplitCp !== null
      ? detail.content.substring(0, codePointsToUtf16(detail.content, activeSplitCp))
      : null;
  const splitEnding =
    activeSplitCp !== null
      ? detail.content.substring(codePointsToUtf16(detail.content, activeSplitCp))
      : null;

  return (
    <section className="joke-details">
      {conflict && (
        <div className="joke-conflict" role="alert">
          <p className="joke-error">{CONFLICT_MESSAGE}</p>
          <button type="button" onClick={() => void load()}>
            Odśwież
          </button>
        </div>
      )}
      {actionError && (
        <p className="joke-error" role="alert">
          {actionError}
        </p>
      )}
      <form className="joke-edit" onSubmit={handleSave} aria-label="Edycja żartu">
        <label htmlFor="joke-detail-content">Treść żartu</label>
        <textarea
          id="joke-detail-content"
          name="content"
          rows={6}
          value={draft}
          onChange={(event) => setDraft(event.target.value)}
        />
        <p className="joke-dates">
          Utworzono: {new Date(detail.createdAt).toLocaleString("pl-PL")}
          <br />
          Zaktualizowano: {new Date(detail.updatedAt).toLocaleString("pl-PL")}
        </p>
        {detail.punchlineStart !== null && (
          <p className="split-clear-warning">
            Uwaga: zapisanie zmian treści usunie istniejący podział.
          </p>
        )}
        <div className="joke-actions">
          <button type="submit" disabled={anyBusy}>
            {busy === "saving" ? "Zapisywanie…" : "Zapisz"}
          </button>
          <button
            type="button"
            className="joke-delete"
            onClick={() => void handleDelete()}
            disabled={anyBusy}
          >
            {busy === "deleting" ? "Usuwanie…" : "Usuń"}
          </button>
          <button type="button" onClick={onBack} disabled={anyBusy}>
            Wróć
          </button>
        </div>
      </form>

      <section className="joke-split" aria-label="Podział żartu">
        <h3>Podział na wstęp i puentę</h3>
        {!splitMode && (
          <>
            {detail.punchlineStart === null ? (
              draftMatchesContent ? (
                <button
                  type="button"
                  onClick={() => {
                    setSplitMode(true);
                    setSplitSelectionStart(null);
                  }}
                  disabled={anyBusy}
                >
                  Ustaw podział
                </button>
              ) : (
                <p className="split-guard">Zapisz zmiany treści, aby ustawić podział.</p>
              )
            ) : (
              <>
                <div className="split-preview" aria-label="Podgląd podziału">
                  <p>
                    <strong>Wstęp:</strong> {splitIntro}
                  </p>
                  {selectedAlt !== null ? (
                    <p>
                      <strong>Podgląd z wybraną puentą:</strong> {splitIntro}
                      {selectedAlt.content}
                    </p>
                  ) : (
                    <p className="split-hint">Brak wybranej puenty alternatywnej.</p>
                  )}
                </div>
                <div className="split-actions">
                  <button
                    type="button"
                    onClick={() => {
                      setSplitMode(true);
                      setSplitSelectionStart(detail.punchlineStart);
                    }}
                    disabled={anyBusy || !draftMatchesContent}
                  >
                    Zmień podział
                  </button>
                  <button
                    type="button"
                    onClick={() => void handleClearSplit()}
                    disabled={anyBusy}
                  >
                    {busySplit === "clearing" ? "Usuwanie podziału…" : "Usuń podział"}
                  </button>
                </div>
              </>
            )}
          </>
        )}

        {splitMode && (
          <div className="split-picker" aria-label="Wybór granicy podziału">
            <p>Kliknij w obszarze treści, aby zaznaczyć granicę między wstępem a puentą.</p>
            <textarea
              aria-label="Treść żartu (wybór podziału)"
              rows={6}
              readOnly
              value={detail.content}
              onSelect={(e) => {
                const utf16Pos = e.currentTarget.selectionStart;
                const cp = utf16ToCodePoints(detail.content, utf16Pos);
                if (cp >= 1 && cp < contentCodePoints) {
                  setSplitSelectionStart(cp);
                } else {
                  setSplitSelectionStart(null);
                }
              }}
            />
            {splitSelectionStart !== null && splitIntro !== null && splitEnding !== null && (
              <div className="split-preview" aria-label="Podgląd podziału">
                <p>
                  <strong>Wstęp:</strong> {splitIntro}
                </p>
                <p>
                  <strong>Puenta:</strong> {splitEnding}
                </p>
                {selectedAlt !== null && (
                  <p>
                    <strong>Podgląd z wybraną puentą:</strong> {splitIntro}
                    {selectedAlt.content}
                  </p>
                )}
              </div>
            )}
            <div className="split-picker-actions">
              <button
                type="button"
                onClick={() => void handleConfirmSplit()}
                disabled={splitSelectionStart === null || busySplit === "setting"}
              >
                {busySplit === "setting" ? "Ustawianie…" : "Potwierdź podział"}
              </button>
              <button
                type="button"
                onClick={() => {
                  setSplitMode(false);
                  setSplitSelectionStart(null);
                }}
                disabled={busySplit === "setting"}
              >
                Anuluj
              </button>
            </div>
          </div>
        )}
      </section>

      <section className="punchline-list" aria-label="Puenty alternatywne">
        <h3>Puenty alternatywne</h3>
        {detail.punchlines.length === 0 && <p>Brak alternatywnych puent.</p>}
        <ul>
          {detail.punchlines.map((p) => (
            <li key={p.id} className={p.selected ? "punchline-selected" : ""}>
              <span className="punchline-content">{p.content}</span>
              {p.selected && <span className="punchline-badge">Wybrana</span>}
              {!p.selected && (
                <button
                  type="button"
                  onClick={() => void handleSelectPunchline(p.id)}
                  disabled={anyBusy}
                >
                  {busyPunchline === p.id ? "Wybieranie…" : "Ustaw jako wybraną"}
                </button>
              )}
            </li>
          ))}
        </ul>
        <form onSubmit={handleAddPunchline} aria-label="Nowa puenta">
          <label htmlFor="punchline-new-content">Nowa puenta</label>
          <textarea
            id="punchline-new-content"
            value={punchlineDraft}
            rows={3}
            onChange={(event) => setPunchlineDraft(event.target.value)}
            disabled={anyBusy}
          />
          <button type="submit" disabled={anyBusy}>
            {busyPunchline === "adding" ? "Dodawanie…" : "Dodaj puentę"}
          </button>
        </form>
      </section>

      <section className="ai-proposals" aria-label="Propozycje puent AI">
        <h3>
          Propozycje puent AI{" "}
          <span className="ai-mock-badge" aria-label="Demonstracja, nie prawdziwe AI">
            DEMO
          </span>
        </h3>

        {detail.punchlineStart === null && (
          <p className="split-nudge">
            Wskazówka: oznacz granicę żartu w sekcji podziału, aby AI lepiej dostosowało
            propozycje.
          </p>
        )}

        {streamStatus !== "streaming" && (
          <button type="button" onClick={() => void handleStartStream()}>
            Zaproponuj 3 puenty
          </button>
        )}
        {streamStatus === "streaming" && (
          <button type="button" onClick={handleCancelStream}>
            Anuluj
          </button>
        )}

        {streamStatus === "streaming" && proposals.length === 0 && (
          <p aria-live="polite">Generowanie propozycji…</p>
        )}

        {streamError !== null && (
          <p className="joke-error" role="alert">
            {streamError}
          </p>
        )}

        {proposals.length > 0 && (
          <ol className="proposal-list">
            {proposals.map((text, idx) => (
              <li key={idx} className="proposal-item">
                <p className="proposal-text">{text}</p>
                {savedProposalSet.has(idx) ? (
                  <span className="proposal-saved">Zapisano</span>
                ) : (
                  <button
                    type="button"
                    onClick={() => void handleSaveProposal(idx)}
                    disabled={savingProposalSet.has(idx)}
                  >
                    {savingProposalSet.has(idx) ? "Zapisywanie…" : "Zapisz jako alternatywę"}
                  </button>
                )}
              </li>
            ))}
          </ol>
        )}
      </section>
    </section>
  );
}
