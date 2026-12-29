import { useCallback, useEffect, useRef, useState, type FormEvent, type RefObject } from "react";
import { ArrowLeft, Sparkles, MoreHorizontal, Trash2 } from "lucide-react";
import {
  addJokeTag,
  addPunchline,
  deleteJoke,
  deletePunchline,
  dismissCandidate,
  duplicateJoke,
  fetchAllCandidates,
  fetchJokeDetail,
  fetchJokeVersions,
  fetchLatestCandidates,
  NotFoundError,
  rateCandidate,
  rateGenerationCandidate,
  removeJokeTag,
  restoreJokeVersion,
  saveJokeVersion,
  selectPunchline,
  startAlternateEndings,
  streamAlternateEndings,
  UnauthorizedError,
  updateJokeStatus,
  VersionConflictError,
  type GenerationCandidateItem,
  type JokeDetail,
  type ProposalEvent,
} from "../api/client.ts";
import { useJokeEditor, introFromDetail, endingFromDetail, type SaveStatus } from "./useJokeEditor.ts";
import JokeVersionHistory from "./JokeVersionHistory.tsx";

const MAX_RECONNECT_ATTEMPTS = 3;
const RECONNECT_BACKOFF_MS: readonly number[] = [1000, 3000, 8000];

function sessionStorageKey(jokeId: number): string {
  return `bank-zartow:active-generation:${jokeId}`;
}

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

type StreamStatus = "idle" | "streaming" | "done" | "error" | "reconnecting";

interface RatingState {
  status: "saving" | "done" | "error" | "unavailable";
  userScore?: number;
  aiScore?: number | null;
  rankerScore?: number | null;
  rankerPosition?: number | null;
  errorMessage?: string;
}

interface GenCandidateRatingState {
  status: "saving" | "done" | "error";
  userScore?: number;
  errorMessage?: string;
}

type SortMode = "default" | "ranker" | "critic";

function stageLabel(stageName: string): string {
  switch (stageName) {
    case "analyzer": return "Analiza wstępu…";
    case "writer": return "Pisanie puent…";
    case "critic": return "Ocena puent…";
    case "doctor": return "Poprawianie puent…";
    case "ranker": return "Ranking puent…";
    default: return "Generowanie propozycji…";
  }
}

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

function rejectionReasonLabel(reason: string | null): string {
  switch (reason) {
    case "TOO_LONG": return "za długa";
    case "DUPLICATE": return "duplikat";
    case "PREDICTABLE_ENDING": return "przewidywalne zakończenie";
    case "GRAMMAR_MISMATCH": return "niezgodność gramatyczna";
    default:
      if (reason !== null && reason.startsWith("THEME_DUPLICATE")) return "duplikat motywu";
      return reason ?? "";
  }
}

export function mechanismLabel(mechanism: string): string {
  switch (mechanism) {
    case "ABSURD": return "Absurd";
    case "ODWROCENIE": return "Odwrócenie";
    case "ANTYKLIMAKS": return "Antyklimaks";
    case "GRA_SLOW": return "Gra słów";
    case "HIPERKONKRET": return "Hiperkonkret";
    case "CZARNY_HUMOR": return "Czarny humor";
    default: {
      // Format unknown enum values: NOWY_MECHANIZM -> "Nowy mechanizm"
      const formatted = mechanism.replace(/_/g, " ").toLowerCase();
      return formatted.charAt(0).toUpperCase() + formatted.slice(1);
    }
  }
}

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

  // SSE stream state — independent of busyPunchline so proposal saves
  // don't block the punchline-add form or the main editing area.
  const [streamStatus, setStreamStatus] = useState<StreamStatus>("idle");
  const [streamError, setStreamError] = useState<string | null>(null);
  const [proposals, setProposals] = useState<ProposalEvent[]>([]);
  const [ratings, setRatings] = useState<Map<string, RatingState>>(new Map());
  const [currentGenerationId, setCurrentGenerationId] = useState<string | null>(null);
  const [allCandidates, setAllCandidates] = useState<GenerationCandidateItem[] | null>(null);
  const [fetchingAllCandidates, setFetchingAllCandidates] = useState(false);
  const [showAllCandidates, setShowAllCandidates] = useState(false);
  const [latestCandidates, setLatestCandidates] = useState<GenerationCandidateItem[] | null>(null);
  const [elapsedSeconds, setElapsedSeconds] = useState(0);
  const [reconnectAttempt, setReconnectAttempt] = useState(0);
  const [currentStage, setCurrentStage] = useState<string | null>(null);
  const [rankerOutcome, setRankerOutcome] = useState<string | null>(null);
  const [sortMode, setSortMode] = useState<SortMode>("default");
  const [genCandidateRatings, setGenCandidateRatings] = useState<Map<number, GenCandidateRatingState>>(new Map());
  const streamAbort = useRef<AbortController | null>(null);
  const streamEpoch = useRef(0);
  const timerRef = useRef<ReturnType<typeof setInterval> | null>(null);
  // Track whether latestCandidates have been fetched for the current jokeId.
  const latestCandidatesFetchedRef = useRef(false);
  // Refs for accessing current state inside callbacks that close over stale values.
  const detailRef = useRef<JokeDetail | null>(null);
  const proposalsRef = useRef<ProposalEvent[]>([]);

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
      clearTimer();
    };
  }, []);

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

  // When the viewed joke changes, stale stream events and proposals belong to
  // the previous joke and must not appear on the new one.
  useEffect(() => {
    streamAbort.current?.abort();
    streamEpoch.current++;
    clearTimer();
    setStreamStatus("idle");
    setStreamError(null);
    setProposals([]);
    setRatings(new Map());
    setGenCandidateRatings(new Map());
    setCurrentGenerationId(null);
    setAllCandidates(null);
    setFetchingAllCandidates(false);
    setShowAllCandidates(false);
    setLatestCandidates(null);
    latestCandidatesFetchedRef.current = false;
    setCurrentStage(null);
    setRankerOutcome(null);
    setSortMode("default");

    const savedGenId = sessionStorage.getItem(sessionStorageKey(jokeId));
    if (savedGenId !== null) {
      const epoch = ++streamEpoch.current;
      setCurrentGenerationId(savedGenId);
      setStreamStatus("reconnecting");
      setReconnectAttempt(1);
      void connectStream(savedGenId, epoch, 0);
    }
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [jokeId]);

  // Monotonic token for reads: a GET response (success or failure) is applied
  // only if no newer read and no save/delete started after it.
  const readEpoch = useRef(0);

  // Track latest draft values in refs so load() can compare without being
  // re-created on every keystroke (setIntroDraft/setEndingDraft are stable).
  const introDraftRef = useRef("");
  const endingDraftRef = useRef("");
  useEffect(() => { introDraftRef.current = introDraft; }, [introDraft]);
  useEffect(() => { endingDraftRef.current = endingDraft; }, [endingDraft]);
  useEffect(() => { detailRef.current = detail; }, [detail]);
  useEffect(() => { proposalsRef.current = proposals; }, [proposals]);

  function clearTimer() {
    if (timerRef.current !== null) {
      clearInterval(timerRef.current);
      timerRef.current = null;
    }
  }

  const connectStream = useCallback(async (generationId: string, epoch: number, attempt: number): Promise<void> => {
    const abort = new AbortController();
    streamAbort.current = abort;
    try {
      await streamAlternateEndings(
        jokeId,
        generationId,
        {
          onProposal(proposal) {
            if (!mounted.current || streamEpoch.current !== epoch) return;
            if (proposal.resultId !== null) {
              setProposals((prev) => {
                if (prev.some((p) => p.resultId === proposal.resultId)) return prev;
                return [...prev, proposal];
              });
            } else {
              setProposals((prev) => [...prev, proposal]);
            }
          },
          onStage(stageName) {
            if (!mounted.current || streamEpoch.current !== epoch) return;
            setCurrentStage(stageName);
          },
          onDone(outcome) {
            if (!mounted.current || streamEpoch.current !== epoch) return;
            setRankerOutcome(outcome);
          },
          onSseError(errorType) {
            if (!mounted.current || streamEpoch.current !== epoch) return;
            clearTimer();
            setStreamStatus("error");
            setStreamError(sseErrorToPolish(errorType));
          },
          onEnd() {
            if (!mounted.current || streamEpoch.current !== epoch) return;
            clearTimer();
            sessionStorage.removeItem(sessionStorageKey(jokeId));
            setStreamStatus("done");
          },
        },
        abort.signal,
      );
    } catch (cause) {
      if (!mounted.current || streamEpoch.current !== epoch) return;
      if (cause instanceof Error && cause.name === "AbortError") {
        clearTimer();
        setStreamStatus("idle");
        return;
      }
      if (cause instanceof UnauthorizedError) {
        clearTimer();
        onSessionExpired();
        return;
      }
      if (cause instanceof NotFoundError) {
        sessionStorage.removeItem(sessionStorageKey(jokeId));
        clearTimer();
        setStreamStatus("idle");
        return;
      }
      if (attempt < MAX_RECONNECT_ATTEMPTS) {
        setReconnectAttempt(attempt + 1);
        setStreamStatus("reconnecting");
        await new Promise<void>((resolve) => setTimeout(resolve, RECONNECT_BACKOFF_MS[attempt]));
        if (!mounted.current || streamEpoch.current !== epoch) return;
        await connectStream(generationId, epoch, attempt + 1);
      } else {
        sessionStorage.removeItem(sessionStorageKey(jokeId));
        clearTimer();
        setStreamStatus("error");
        setStreamError("Błąd sieci. Spróbuj ponownie.");
      }
    }
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [jokeId, onSessionExpired]);

  function invalidateStream() {
    streamEpoch.current++;
    streamAbort.current?.abort();
    clearTimer();
    setStreamStatus("idle");
    setStreamError(null);
    setProposals([]);
    setRatings(new Map());
    setGenCandidateRatings(new Map());
    setCurrentGenerationId(null);
    setAllCandidates(null);
    setFetchingAllCandidates(false);
    setShowAllCandidates(false);
    setCurrentStage(null);
    setRankerOutcome(null);
    setSortMode("default");
  }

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

  useEffect(() => {
    const handler = () => {
      if (document.visibilityState !== "visible") return;
      if ((streamStatus === "reconnecting" || streamStatus === "error") && currentGenerationId !== null) {
        streamAbort.current?.abort();
        const epoch = ++streamEpoch.current;
        setStreamStatus("reconnecting");
        setReconnectAttempt(1);
        setStreamError(null);
        void connectStream(currentGenerationId, epoch, 0);
      }
    };
    document.addEventListener("visibilitychange", handler);
    return () => document.removeEventListener("visibilitychange", handler);
  }, [streamStatus, currentGenerationId, connectStream]);

  async function handleStartStream() {
    if (detail === null) return;
    streamAbort.current?.abort();
    const epoch = ++streamEpoch.current;

    // Disable the button immediately — prevents double-click before any await.
    // We use "streaming" so the button disappears; it reverts to "idle" on failure.
    clearTimer();
    setStreamStatus("streaming");
    setStreamError(null);
    setProposals([]);
    setRatings(new Map());
    setGenCandidateRatings(new Map());
    setCurrentGenerationId(null);
    setAllCandidates(null);
    setFetchingAllCandidates(false);
    setShowAllCandidates(false);
    setCurrentStage(null);
    setRankerOutcome(null);
    setSortMode("default");
    // Note: elapsed timer is started only after flush succeeds, not here.

    // If the last save already ended in conflict or error, block AI start: the
    // user must refresh first (the conflict banner is already visible).
    if (editorSaveStatusRef.current === "conflict" || editorSaveStatusRef.current === "error") {
      setStreamStatus("idle");
      return;
    }

    // Flush any pending or in-flight save before calling the AI endpoint, so
    // the generation always works on content that is actually on the server.
    if (checkIsDirty() || editorSaveStatusRef.current === "saving") {
      await flushPendingSave();
      if (!mounted.current || streamEpoch.current !== epoch) return;
      // TypeScript narrows the type before this await; re-read to defeat stale narrowing.
      const postFlushStatus = editorSaveStatusRef.current as SaveStatus;
      if (postFlushStatus === "conflict" || postFlushStatus === "error") {
        setStreamStatus("idle");
        return;
      }
    }

    // Start the elapsed timer only now — after flush, before the network call.
    setElapsedSeconds(0);
    timerRef.current = setInterval(() => {
      setElapsedSeconds((s) => s + 1);
    }, 1000);

    let generationId: string;
    try {
      generationId = await startAlternateEndings(jokeId, editorVersionRef.current);
    } catch (cause) {
      if (!mounted.current || streamEpoch.current !== epoch) return;
      if (cause instanceof Error && cause.name === "AbortError") {
        clearTimer();
        setStreamStatus("idle");
        return;
      }
      if (cause instanceof UnauthorizedError) {
        clearTimer();
        onSessionExpired();
        return;
      }
      if (cause instanceof VersionConflictError) {
        // Backend detected a concurrent edit between our flush and this call.
        // Show the conflict banner so the user knows to refresh.
        clearTimer();
        setStreamStatus("idle");
        setConflict(true);
        return;
      }
      clearTimer();
      setStreamStatus("error");
      setStreamError("Błąd sieci. Spróbuj ponownie.");
      return;
    }

    if (!mounted.current || streamEpoch.current !== epoch) return;
    setCurrentGenerationId(generationId);
    sessionStorage.setItem(sessionStorageKey(jokeId), generationId);
    await connectStream(generationId, epoch, 0);
  }

  function handleRetryConnect() {
    if (currentGenerationId === null) return;
    streamAbort.current?.abort();
    const epoch = ++streamEpoch.current;
    setStreamStatus("reconnecting");
    setReconnectAttempt(1);
    setStreamError(null);
    void connectStream(currentGenerationId, epoch, 0);
  }

  function handleCancelStream() {
    // Increment epoch first so any in-flight callbacks from the cancelled
    // generation are ignored even before the AbortError fires asynchronously.
    streamEpoch.current++;
    streamAbort.current?.abort();
    clearTimer();
    sessionStorage.removeItem(sessionStorageKey(jokeId));
    setStreamStatus("idle");
  }

  async function handleRateProposal(proposal: ProposalEvent, score: number) {
    if (proposal.candidateId === null || proposal.resultId === null) return;
    const { candidateId, resultId } = proposal;

    if (ratings.get(resultId)?.status === "saving") return;

    const capturedEpoch = streamEpoch.current;

    setRatings((prev) => new Map(prev).set(resultId, { status: "saving" }));

    try {
      const result = await rateCandidate(jokeId, candidateId, resultId, score);
      if (!mounted.current || streamEpoch.current !== capturedEpoch) return;
      setRatings((prev) =>
        new Map(prev).set(resultId, {
          status: "done",
          userScore: result.userScore,
          aiScore: result.aiScore,
          rankerScore: result.rankerScore,
          rankerPosition: result.rankerPosition,
        }),
      );
    } catch (cause) {
      if (!mounted.current || streamEpoch.current !== capturedEpoch) return;
      if (cause instanceof UnauthorizedError) {
        onSessionExpired();
        return;
      }
      if (cause instanceof NotFoundError) {
        setRatings((prev) => new Map(prev).set(resultId, { status: "unavailable" }));
        return;
      }
      const message =
        cause instanceof TypeError
          ? "Błąd sieci. Spróbuj ponownie."
          : cause instanceof Error
            ? cause.message
            : "Błąd sieci. Spróbuj ponownie.";
      setRatings((prev) => new Map(prev).set(resultId, { status: "error", errorMessage: message }));
    }
  }

  async function handleRateGenerationCandidate(candidateId: number, score: number) {
    const capturedEpoch = streamEpoch.current;
    setGenCandidateRatings((prev) => new Map(prev).set(candidateId, { status: "saving" }));
    try {
      const result = await rateGenerationCandidate(jokeId, candidateId, score);
      if (!mounted.current || streamEpoch.current !== capturedEpoch) return;
      setGenCandidateRatings((prev) =>
        new Map(prev).set(candidateId, { status: "done", userScore: result.userScore }),
      );
    } catch (cause) {
      if (!mounted.current || streamEpoch.current !== capturedEpoch) return;
      if (cause instanceof UnauthorizedError) {
        onSessionExpired();
        return;
      }
      const message =
        cause instanceof TypeError
          ? "Błąd sieci. Spróbuj ponownie."
          : cause instanceof Error
            ? cause.message
            : "Błąd sieci. Spróbuj ponownie.";
      setGenCandidateRatings((prev) =>
        new Map(prev).set(candidateId, { status: "error", errorMessage: message }),
      );
    }
  }

  async function handleShowAllCandidates() {
    if (currentGenerationId === null) return;
    if (allCandidates !== null) {
      setShowAllCandidates((prev) => !prev);
      return;
    }
    setFetchingAllCandidates(true);
    try {
      const candidates = await fetchAllCandidates(jokeId, currentGenerationId);
      if (!mounted.current) return;
      setAllCandidates(candidates);
      // Initialize ratings from pre-existing userScore values loaded from DB
      const initialRatings = new Map<number, GenCandidateRatingState>();
      for (const c of candidates) {
        if (c.userScore !== null) {
          initialRatings.set(c.id, { status: "done", userScore: c.userScore });
        }
      }
      setGenCandidateRatings(initialRatings);
      setShowAllCandidates(true);
    } catch (cause) {
      if (!mounted.current) return;
      if (cause instanceof UnauthorizedError) {
        onSessionExpired();
      }
    } finally {
      if (mounted.current) {
        setFetchingAllCandidates(false);
      }
    }
  }

  // Fetch latest candidates once per mount/jokeId, if no active stream is running.
  useEffect(() => {
    if (detail === null || latestCandidatesFetchedRef.current) return;
    if (streamStatus === "streaming" || streamStatus === "reconnecting") return;
    latestCandidatesFetchedRef.current = true;
    void (async () => {
      try {
        const candidates = await fetchLatestCandidates(jokeId);
        if (!mounted.current) return;
        setLatestCandidates(candidates);
        if (candidates.length > 0) {
          const initRatings = new Map<number, GenCandidateRatingState>();
          for (const c of candidates) {
            if (c.userScore !== null) {
              initRatings.set(c.id, { status: "done", userScore: c.userScore });
            }
          }
          setGenCandidateRatings(initRatings);
        }
      } catch (cause) {
        if (!mounted.current) return;
        if (cause instanceof UnauthorizedError) onSessionExpired();
        setLatestCandidates([]);
      }
    })();
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [detail, streamStatus]);

  async function handleDismissCandidate(candidateId: number) {
    // Optimistic: remove from view immediately.
    setLatestCandidates((prev) => prev === null ? null : prev.filter((c) => c.id !== candidateId));
    try {
      await dismissCandidate(jokeId, candidateId);
    } catch (cause) {
      if (!mounted.current) return;
      if (cause instanceof UnauthorizedError) onSessionExpired();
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
      <section className="punchline-list" aria-label="Puenty alternatywne">
        <div className="section-header">
          <h2 className="section-h2">Puenty alternatywne</h2>
          {detail.punchlines.length > 0 && (
            <span className="section-count">{detail.punchlines.length}</span>
          )}
        </div>

        {detail.punchlines.length === 0 && (
          <div className="punchline-empty">Brak alternatywnych puent.</div>
        )}

        {detail.punchlines.length > 0 && (
          <ul className="punchline-items">
            {detail.punchlines.map((p) => (
              <li
                key={p.id}
                className={`punchline-item${p.selected ? " punchline-item--selected" : ""}`}
              >
                <span className="punchline-content">{p.content}</span>
                {p.selected && <span className="punchline-badge">Wybrana</span>}
                {!p.selected && (
                  <button
                    type="button"
                    className="punchline-select-btn"
                    onClick={() => void handleSelectPunchline(p.id)}
                    disabled={anyBusy}
                  >
                    {busyPunchline === p.id ? "Wybieranie…" : "Ustaw jako wybraną"}
                  </button>
                )}
                <button
                  type="button"
                  className="punchline-delete-btn"
                  aria-label="Usuń puentę"
                  onClick={() => void handleDeletePunchline(p.id)}
                  disabled={anyBusy}
                >
                  {deletingPunchlineId === p.id
                    ? "…"
                    : <Trash2 size={16} aria-hidden="true" />}
                </button>
              </li>
            ))}
          </ul>
        )}

        <form onSubmit={handleAddPunchline} aria-label="Nowa puenta">
          <div className="punchline-add-row">
            <label htmlFor="punchline-new-content" className="sr-only">
              Nowa puenta
            </label>
            <textarea
              id="punchline-new-content"
              className="punchline-add-input"
              value={punchlineDraft}
              rows={2}
              onChange={(event) => setPunchlineDraft(event.target.value)}
              disabled={anyBusy}
              placeholder="Nowa puenta…"
            />
            <button
              type="submit"
              className="punchline-add-btn"
              disabled={anyBusy}
            >
              {busyPunchline === "adding" ? "Dodawanie…" : "Dodaj puentę"}
            </button>
          </div>
        </form>
      </section>

      {/* AI proposals */}
      <section className="ai-proposals" aria-label="Propozycje puent AI">
        <div className="ai-header">
          <Sparkles size={20} aria-hidden="true" />
          <h2 className="ai-title">Propozycje AI</h2>
        </div>

        {endingDraft === "" && (
          <p className="ai-nudge">
            Wskazówka: wpisz oryginalną puentę, aby AI lepiej dostosowało propozycje.
          </p>
        )}

        {streamStatus !== "streaming" && streamStatus !== "reconnecting" && (
          currentGenerationId !== null && streamStatus === "error" ? (
            <button
              type="button"
              className="ai-start-btn"
              onClick={handleRetryConnect}
            >
              Spróbuj ponownie
            </button>
          ) : (
            <button
              type="button"
              className="ai-start-btn"
              onClick={() => void handleStartStream()}
            >
              <Sparkles size={16} aria-hidden="true" />
              Zaproponuj puenty
            </button>
          )
        )}
        {(streamStatus === "streaming" || streamStatus === "reconnecting") && (
          <button type="button" className="ai-cancel-btn" onClick={handleCancelStream}>
            Anuluj
          </button>
        )}

        {streamStatus === "streaming" && proposals.length === 0 && (
          <div className="ai-loading-row">
            <span className="ai-spinner" aria-hidden="true" />
            <p className="ai-loading">
              <span aria-live="polite">
                {currentStage !== null ? stageLabel(currentStage) : "Generowanie propozycji…"}
              </span>
              <span aria-hidden="true"> ({elapsedSeconds}s)</span>
            </p>
          </div>
        )}

        {streamStatus === "reconnecting" && (
          <div className="ai-loading-row">
            <span className="ai-spinner" aria-hidden="true" />
            <p className="ai-loading">
              <span aria-live="polite">
                Wznawianie połączenia… (próba {reconnectAttempt}/{MAX_RECONNECT_ATTEMPTS})
              </span>
            </p>
          </div>
        )}

        {streamError !== null && (
          <p className="ai-error" role="alert">
            {streamError}
          </p>
        )}

        {proposals.length > 0 && (rankerOutcome === "FALLBACK_ERROR" || rankerOutcome === "FALLBACK_EMPTY") && (
          <p className="ranker-fallback-info" role="status">
            Ranker nie zadziałał — kolejność pochodzi z ocen Critica.
          </p>
        )}

        {proposals.length > 0 && (
          <ol className="proposal-list">
            {proposals.map((proposal, idx) => {
              const key = proposal.resultId !== null ? proposal.resultId : `no-id-${idx}`;
              const hasIds = proposal.candidateId !== null && proposal.resultId !== null;
              const ratingState = proposal.resultId !== null ? ratings.get(proposal.resultId) : undefined;
              return (
                <li key={key} className="proposal-item">
                  <p className="proposal-text">{proposal.text}</p>
                  <div className="proposal-rating">
                    {!hasIds || ratingState?.status === "unavailable" ? (
                      <span className="proposal-rating-unavailable">Ocena niedostępna</span>
                    ) : ratingState?.status === "done" ? (
                      <>
                        <span className="proposal-rating-score">
                          Twoja ocena {ratingState.userScore}/5
                        </span>
                        {ratingState.aiScore != null ? (
                          <span className="proposal-rating-ai">
                            Critic {(ratingState.aiScore as number).toLocaleString("pl-PL")}/10
                          </span>
                        ) : (
                          <span className="proposal-rating-ai">Brak oceny AI</span>
                        )}
                        {ratingState.rankerScore != null && (
                          <span className="proposal-rating-ranker">
                            Ranker {ratingState.rankerScore}/100{ratingState.rankerPosition != null ? ` · miejsce ${ratingState.rankerPosition}` : ""}
                          </span>
                        )}
                      </>
                    ) : (
                      <>
                        {ratingState?.status === "error" && ratingState.errorMessage && (
                          <p className="proposal-rating-error" role="alert">
                            {ratingState.errorMessage}
                          </p>
                        )}
                        <div role="group" aria-label="Ocena puenty">
                          {[1, 2, 3, 4, 5].map((n) => (
                            <button
                              key={n}
                              type="button"
                              className="proposal-rating-btn"
                              aria-label={`Oceń na ${n} z 5`}
                              onClick={() => void handleRateProposal(proposal, n)}
                              disabled={ratingState?.status === "saving"}
                            >
                              {n}
                            </button>
                          ))}
                        </div>
                      </>
                    )}
                  </div>
                </li>
              );
            })}
          </ol>
        )}

        {streamStatus === "idle" && proposals.length === 0 && latestCandidates !== null && latestCandidates.length > 0 && (
          <ul className="all-candidates-list">
            {latestCandidates.map((c) => {
              const genRating = genCandidateRatings.get(c.id);
              return (
                <li key={c.id} className="all-candidates-item">
                  <span className="all-candidates-text">{c.text}</span>
                  <div className="all-candidates-badges">
                    <span className="all-candidates-mechanism">{mechanismLabel(c.mechanism)}</span>
                    {c.status === "ACCEPTED" ? (
                      <>
                        <span className="all-candidates-accepted">Zaakceptowana</span>
                        {c.aiScore !== null ? (
                          <span className="all-candidates-ai-score">Ocena AI: {c.aiScore.toLocaleString('pl-PL')}/10</span>
                        ) : (
                          <span className="all-candidates-ai-score-missing">Brak oceny AI</span>
                        )}
                        {c.rankerScore !== null ? (
                          <span className="all-candidates-ranker-score">
                            Ranker: {c.rankerScore}/100{c.rankerPosition !== null ? ` · miejsce ${c.rankerPosition}` : ""}
                          </span>
                        ) : (
                          <span className="all-candidates-ranker-score-missing">Brak oceny rankera</span>
                        )}
                      </>
                    ) : (
                      <>
                        <span className="all-candidates-status-rejected">Odrzucona</span>
                        <span className="all-candidates-reason">{rejectionReasonLabel(c.rejectionReason)}</span>
                        {c.aiScore !== null && (
                          <span className="all-candidates-ai-score">Ocena AI: {c.aiScore.toLocaleString('pl-PL')}/10</span>
                        )}
                        {c.rankerScore !== null && (
                          <span className="all-candidates-ranker-score">
                            Ranker: {c.rankerScore}/100{c.rankerPosition !== null ? ` · miejsce ${c.rankerPosition}` : ""}
                          </span>
                        )}
                      </>
                    )}
                  </div>
                  <div className="all-candidates-rating">
                    {genRating?.status === "done" ? (
                      <span className="all-candidates-rating-score">
                        Twoja ocena {genRating.userScore}/5
                      </span>
                    ) : (
                      <>
                        {genRating?.status === "error" && genRating.errorMessage && (
                          <p className="all-candidates-rating-error" role="alert">
                            {genRating.errorMessage}
                          </p>
                        )}
                        <div role="group" aria-label="Ocena puenty">
                          {[1, 2, 3, 4, 5].map((n) => (
                            <button
                              key={n}
                              type="button"
                              className="all-candidates-rating-btn"
                              aria-label={`Oceń na ${n} z 5`}
                              onClick={() => void handleRateGenerationCandidate(c.id, n)}
                              disabled={genRating?.status === "saving"}
                            >
                              {n}
                            </button>
                          ))}
                        </div>
                      </>
                    )}
                  </div>
                  <button
                    type="button"
                    className="all-candidates-dismiss-btn"
                    aria-label="Usuń propozycję"
                    onClick={() => void handleDismissCandidate(c.id)}
                  >
                    Usuń
                  </button>
                  <button
                    type="button"
                    className="all-candidates-promote-btn"
                    onClick={() => void handlePromoteCandidate(c.id, c.text)}
                    disabled={busyCandidate !== null}
                  >
                    {busyCandidate === c.id ? "Ustawianie…" : "Ustaw jako główną puentę"}
                  </button>
                </li>
              );
            })}
          </ul>
        )}

        {streamStatus === "done" && currentGenerationId !== null && (
          <div className="all-candidates">
            <button
              type="button"
              className="all-candidates-btn"
              onClick={() => void handleShowAllCandidates()}
              disabled={fetchingAllCandidates}
            >
              {fetchingAllCandidates
                ? "Pobieranie…"
                : showAllCandidates && allCandidates !== null
                  ? `Ukryj wszystkie puenty${allCandidates.length > 0 ? ` (${allCandidates.length})` : ""}`
                  : allCandidates !== null && allCandidates.length > 0
                    ? `Pokaż wszystkie puenty (${allCandidates.length})`
                    : "Pokaż wszystkie puenty"}
            </button>

            {showAllCandidates && allCandidates !== null && (
              allCandidates.length === 0 ? (
                <p className="all-candidates-empty">Brak dodatkowych danych (tryb classic)</p>
              ) : (
                <>
                  {rankerOutcome === "APPLIED" && (
                    <div className="all-candidates-sort" role="group" aria-label="Sortowanie listy">
                      <button
                        type="button"
                        className={`all-candidates-sort-btn${sortMode === "default" ? " all-candidates-sort-btn--active" : ""}`}
                        onClick={() => setSortMode("default")}
                      >
                        Domyślne
                      </button>
                      <button
                        type="button"
                        className={`all-candidates-sort-btn${sortMode === "ranker" ? " all-candidates-sort-btn--active" : ""}`}
                        onClick={() => setSortMode("ranker")}
                      >
                        Ranker
                      </button>
                      <button
                        type="button"
                        className={`all-candidates-sort-btn${sortMode === "critic" ? " all-candidates-sort-btn--active" : ""}`}
                        onClick={() => setSortMode("critic")}
                      >
                        Critic
                      </button>
                    </div>
                  )}
                  <ul className="all-candidates-list">
                    {[...allCandidates].sort((a, b) => {
                      if (sortMode === "ranker") {
                        const aPos = a.rankerPosition ?? null;
                        const bPos = b.rankerPosition ?? null;
                        const aScore = a.rankerScore ?? null;
                        const bScore = b.rankerScore ?? null;
                        if (aPos !== null && bPos !== null) return aPos - bPos;
                        if (aPos !== null) return -1;
                        if (bPos !== null) return 1;
                        if (aScore !== null && bScore !== null) return bScore - aScore;
                        if (aScore !== null) return -1;
                        if (bScore !== null) return 1;
                        return 0;
                      }
                      if (sortMode === "critic") {
                        const aScore = a.aiScore ?? null;
                        const bScore = b.aiScore ?? null;
                        if (aScore !== null && bScore !== null) return bScore - aScore;
                        if (aScore !== null) return -1;
                        if (bScore !== null) return 1;
                        return 0;
                      }
                      return 0;
                    }).map((c) => {
                      const genRating = genCandidateRatings.get(c.id);
                      return (
                        <li key={c.id} className="all-candidates-item">
                          <span className="all-candidates-text">{c.text}</span>
                          <div className="all-candidates-badges">
                            <span className="all-candidates-mechanism">{mechanismLabel(c.mechanism)}</span>
                            {c.status === "ACCEPTED" ? (
                              <>
                                <span className="all-candidates-accepted">Zaakceptowana</span>
                                {c.aiScore !== null ? (
                                  <span className="all-candidates-ai-score">Ocena AI: {c.aiScore.toLocaleString('pl-PL')}/10</span>
                                ) : (
                                  <span className="all-candidates-ai-score-missing">Brak oceny AI</span>
                                )}
                                {c.rankerScore !== null ? (
                                  <span className="all-candidates-ranker-score">
                                    Ranker: {c.rankerScore}/100{c.rankerPosition !== null ? ` · miejsce ${c.rankerPosition}` : ""}
                                  </span>
                                ) : (
                                  <span className="all-candidates-ranker-score-missing">Brak oceny rankera</span>
                                )}
                              </>
                            ) : (
                              <>
                                <span className="all-candidates-status-rejected">Odrzucona</span>
                                <span className="all-candidates-reason">{rejectionReasonLabel(c.rejectionReason)}</span>
                                {c.aiScore !== null && (
                                  <span className="all-candidates-ai-score">Ocena AI: {c.aiScore.toLocaleString('pl-PL')}/10</span>
                                )}
                                {c.rankerScore !== null && (
                                  <span className="all-candidates-ranker-score">
                                    Ranker: {c.rankerScore}/100{c.rankerPosition !== null ? ` · miejsce ${c.rankerPosition}` : ""}
                                  </span>
                                )}
                              </>
                            )}
                          </div>
                          <div className="all-candidates-rating">
                            {genRating?.status === "done" ? (
                              <span className="all-candidates-rating-score">
                                Twoja ocena {genRating.userScore}/5
                              </span>
                            ) : (
                              <>
                                {genRating?.status === "error" && genRating.errorMessage && (
                                  <p className="all-candidates-rating-error" role="alert">
                                    {genRating.errorMessage}
                                  </p>
                                )}
                                <div role="group" aria-label="Ocena puenty">
                                  {[1, 2, 3, 4, 5].map((n) => (
                                    <button
                                      key={n}
                                      type="button"
                                      className="all-candidates-rating-btn"
                                      aria-label={`Oceń na ${n} z 5`}
                                      onClick={() => void handleRateGenerationCandidate(c.id, n)}
                                      disabled={genRating?.status === "saving"}
                                    >
                                      {n}
                                    </button>
                                  ))}
                                </div>
                              </>
                            )}
                          </div>
                          <button
                            type="button"
                            className="all-candidates-promote-btn"
                            onClick={() => void handlePromoteCandidate(c.id, c.text)}
                            disabled={busyCandidate !== null}
                          >
                            {busyCandidate === c.id ? "Ustawianie…" : "Ustaw jako główną puentę"}
                          </button>
                        </li>
                      );
                    })}
                  </ul>
                </>
              )
            )}
          </div>
        )}
      </section>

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
