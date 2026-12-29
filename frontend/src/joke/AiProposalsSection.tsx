import { useState } from "react";
import { Sparkles } from "lucide-react";
import { type GenerationCandidateItem, type ProposalEvent } from "../api/client.ts";
import GenerationControlSection, {
  type StreamStatus,
  type SortMode,
  type GenCandidateRatingState,
  mechanismLabel,
  rejectionReasonLabel,
} from "./GenerationControlSection.tsx";

export interface RatingState {
  status: "saving" | "done" | "error" | "unavailable";
  userScore?: number;
  aiScore?: number | null;
  rankerScore?: number | null;
  rankerPosition?: number | null;
  errorMessage?: string;
}

interface AiProposalsSectionProps {
  endingDraft: string;
  streamStatus: StreamStatus;
  streamError: string | null;
  currentGenerationId: string | null;
  proposals: ProposalEvent[];
  currentStage: string | null;
  elapsedSeconds: number;
  reconnectAttempt: number;
  rankerOutcome: string | null;
  sortMode: SortMode;
  setSortMode: (mode: SortMode) => void;
  allCandidates: GenerationCandidateItem[] | null;
  fetchingAllCandidates: boolean;
  showAllCandidates: boolean;
  latestCandidates: GenerationCandidateItem[] | null;
  ratings: Map<string, RatingState>;
  genCandidateRatings: Map<number, GenCandidateRatingState>;
  busyCandidate: number | null;
  onStartStream: () => void;
  onRetryConnect: () => void;
  onCancelStream: () => void;
  onShowAllCandidates: () => void;
  onRateProposal: (proposal: ProposalEvent, score: number) => void;
  onDismissCandidate: (id: number) => void;
  onPromoteCandidate: (id: number, text: string) => void;
  onRateGenerationCandidate: (id: number, score: number) => void;
}

export default function AiProposalsSection({
  endingDraft,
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
  latestCandidates,
  ratings,
  genCandidateRatings,
  busyCandidate,
  onStartStream,
  onRetryConnect,
  onCancelStream,
  onShowAllCandidates,
  onRateProposal,
  onDismissCandidate,
  onPromoteCandidate,
  onRateGenerationCandidate,
}: AiProposalsSectionProps) {
  const [editingCandidateId, setEditingCandidateId] = useState<number | null>(null);
  const [draftText, setDraftText] = useState("");

  return (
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

      <GenerationControlSection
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
        busyCandidate={busyCandidate}
        genCandidateRatings={genCandidateRatings}
        onStartStream={onStartStream}
        onRetryConnect={onRetryConnect}
        onCancelStream={onCancelStream}
        onShowAllCandidates={onShowAllCandidates}
        onPromoteCandidate={onPromoteCandidate}
        onRateGenerationCandidate={onRateGenerationCandidate}
      >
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
                              onClick={() => void onRateProposal(proposal, n)}
                              disabled={ratingState?.status === "saving"}
                            >
                              {n}
                            </button>
                          ))}
                        </div>
                      </>
                    )}
                  </div>
                  {hasIds && proposal.candidateId !== null && editingCandidateId !== proposal.candidateId && (
                    <button
                      type="button"
                      className="proposal-edit-btn"
                      onClick={() => {
                        setEditingCandidateId(proposal.candidateId!);
                        setDraftText(proposal.text);
                      }}
                    >
                      Edytuj i zapisz
                    </button>
                  )}
                  {hasIds && proposal.candidateId !== null && editingCandidateId === proposal.candidateId && (
                    <div className="proposal-edit-area">
                      <textarea
                        className="proposal-edit-textarea"
                        value={draftText}
                        onChange={(e) => setDraftText(e.target.value)}
                      />
                      <div className="proposal-edit-actions">
                        <button
                          type="button"
                          className="proposal-save-edit-btn"
                          onClick={() => {
                            onPromoteCandidate(proposal.candidateId!, draftText);
                            setEditingCandidateId(null);
                          }}
                        >
                          Zapisz
                        </button>
                        <button
                          type="button"
                          className="proposal-cancel-edit-btn"
                          onClick={() => setEditingCandidateId(null)}
                        >
                          Anuluj
                        </button>
                      </div>
                    </div>
                  )}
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
                  {editingCandidateId === c.id ? (
                    <div className="proposal-edit-area">
                      <textarea
                        className="proposal-edit-textarea"
                        value={draftText}
                        onChange={(e) => setDraftText(e.target.value)}
                      />
                      <div className="proposal-edit-actions">
                        <button
                          type="button"
                          className="proposal-save-edit-btn"
                          onClick={() => {
                            onPromoteCandidate(c.id, draftText);
                            setEditingCandidateId(null);
                          }}
                        >
                          Zapisz
                        </button>
                        <button
                          type="button"
                          className="proposal-cancel-edit-btn"
                          onClick={() => setEditingCandidateId(null)}
                        >
                          Anuluj
                        </button>
                      </div>
                    </div>
                  ) : (
                    <button
                      type="button"
                      className="proposal-edit-btn"
                      onClick={() => {
                        setEditingCandidateId(c.id);
                        setDraftText(c.text);
                      }}
                    >
                      Edytuj i zapisz
                    </button>
                  )}
                  <button
                    type="button"
                    className="all-candidates-dismiss-btn"
                    aria-label="Usuń propozycję"
                    onClick={() => void onDismissCandidate(c.id)}
                  >
                    Usuń
                  </button>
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
        )}
      </GenerationControlSection>
    </section>
  );
}
