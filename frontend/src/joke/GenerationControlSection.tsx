import { type ReactNode } from "react";
import { Sparkles } from "lucide-react";
import { type GenerationCandidateItem } from "../api/client.ts";

export type StreamStatus = "idle" | "streaming" | "done" | "error" | "reconnecting";
export type SortMode = "default" | "ranker" | "critic";

export interface GenCandidateRatingState {
  status: "saving" | "done" | "error";
  userScore?: number;
  errorMessage?: string;
}

export const MAX_RECONNECT_ATTEMPTS = 3;
export const RECONNECT_BACKOFF_MS: readonly number[] = [1000, 3000, 8000];

export function mechanismLabel(mechanism: string): string {
  switch (mechanism) {
    case "ABSURD": return "Absurd";
    case "ODWROCENIE": return "Odwrócenie";
    case "ANTYKLIMAKS": return "Antyklimaks";
    case "GRA_SLOW": return "Gra słów";
    case "HIPERKONKRET": return "Hiperkonkret";
    case "CZARNY_HUMOR": return "Czarny humor";
    default: {
      const formatted = mechanism.replace(/_/g, " ").toLowerCase();
      return formatted.charAt(0).toUpperCase() + formatted.slice(1);
    }
  }
}

export function rejectionReasonLabel(reason: string | null): string {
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

interface GenerationControlSectionProps {
  streamStatus: StreamStatus;
  streamError: string | null;
  currentGenerationId: string | null;
  proposals: { length: number };
  currentStage: string | null;
  elapsedSeconds: number;
  reconnectAttempt: number;
  rankerOutcome: string | null;
  sortMode: SortMode;
  setSortMode: (mode: SortMode) => void;
  allCandidates: GenerationCandidateItem[] | null;
  fetchingAllCandidates: boolean;
  showAllCandidates: boolean;
  busyCandidate: number | null;
  genCandidateRatings: Map<number, GenCandidateRatingState>;
  onStartStream: () => void;
  onRetryConnect: () => void;
  onCancelStream: () => void;
  onShowAllCandidates: () => void;
  onPromoteCandidate: (id: number, text: string) => void;
  onRateGenerationCandidate: (id: number, score: number) => void;
  children?: ReactNode;
}

export default function GenerationControlSection({
  streamStatus,
  streamError,
  currentGenerationId,
  proposals,
  currentStage,
  elapsedSeconds,
  reconnectAttempt,
  rankerOutcome,
  sortMode,
  setSortMode,
  allCandidates,
  fetchingAllCandidates,
  showAllCandidates,
  busyCandidate,
  genCandidateRatings,
  onStartStream,
  onRetryConnect,
  onCancelStream,
  onShowAllCandidates,
  onPromoteCandidate,
  onRateGenerationCandidate,
  children,
}: GenerationControlSectionProps) {
  return (
    <>
      {streamStatus !== "streaming" && streamStatus !== "reconnecting" && (
        currentGenerationId !== null && streamStatus === "error" ? (
          <button
            type="button"
            className="ai-start-btn"
            onClick={onRetryConnect}
          >
            Spróbuj ponownie
          </button>
        ) : (
          <button
            type="button"
            className="ai-start-btn"
            onClick={() => void onStartStream()}
          >
            <Sparkles size={16} aria-hidden="true" />
            Zaproponuj puenty
          </button>
        )
      )}
      {(streamStatus === "streaming" || streamStatus === "reconnecting") && (
        <button type="button" className="ai-cancel-btn" onClick={onCancelStream}>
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

      {children}

      {streamStatus === "done" && currentGenerationId !== null && (
        <div className="all-candidates">
          <button
            type="button"
            className="all-candidates-btn"
            onClick={() => void onShowAllCandidates()}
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
                                    onClick={() => void onRateGenerationCandidate(c.id, n)}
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
                          onClick={() => void onPromoteCandidate(c.id, c.text)}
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
    </>
  );
}
