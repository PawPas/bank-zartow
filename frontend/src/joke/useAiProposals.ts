import { useCallback, useEffect, useRef, useState, type RefObject } from "react";
import {
  dismissCandidate,
  fetchAllCandidates,
  fetchLatestCandidates,
  rateCandidate,
  rateGenerationCandidate,
  startAlternateEndings,
  streamAlternateEndings,
  UnauthorizedError,
  NotFoundError,
  VersionConflictError,
  type GenerationCandidateItem,
  type ProposalEvent,
} from "../api/client.ts";
import {
  type StreamStatus,
  type SortMode,
  type GenCandidateRatingState,
  MAX_RECONNECT_ATTEMPTS,
  RECONNECT_BACKOFF_MS,
} from "./GenerationControlSection.tsx";
import { type RatingState } from "./AiProposalsSection.tsx";
import { type SaveStatus } from "./useJokeEditor.ts";

interface UseAiProposalsOptions {
  mounted: RefObject<boolean>;
  onSessionExpired: () => void;
  editorSaveStatusRef: RefObject<SaveStatus>;
  editorVersionRef: RefObject<number>;
  checkIsDirty: () => boolean;
  flushPendingSave: () => Promise<void>;
  onConflict: () => void;
  detailExists: boolean;
}

function sessionStorageKey(jokeId: number): string {
  return `bank-zartow:active-generation:${jokeId}`;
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

export default function useAiProposals(jokeId: number, options: UseAiProposalsOptions) {
  const {
    mounted,
    onSessionExpired,
    editorSaveStatusRef,
    editorVersionRef,
    checkIsDirty,
    flushPendingSave,
    onConflict,
    detailExists,
  } = options;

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
  const latestCandidatesFetchedRef = useRef(false);

  useEffect(() => {
    return () => {
      streamAbort.current?.abort();
      if (timerRef.current !== null) {
        clearInterval(timerRef.current);
        timerRef.current = null;
      }
    };
  }, []);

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

  // Fetch latest candidates once per mount/jokeId, if no active stream is running.
  useEffect(() => {
    if (!detailExists || latestCandidatesFetchedRef.current) return;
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
  }, [detailExists, streamStatus]);

  async function handleStartStream() {
    if (!detailExists) return;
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
        onConflict();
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

  return {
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
  };
}
