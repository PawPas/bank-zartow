package pl.bankzartow.post;

/**
 * Discriminated union of events emitted by {@link AlternateEndingsGenerator}.
 * The stream interleaves stage-transition signals with actual ending proposals.
 */
public sealed interface GenerationEvent {

    /** Emitted just before a pipeline stage begins. */
    record StageReached(String stageName) implements GenerationEvent {}

    /**
     * Wraps one alternate ending proposal. {@code candidateId} is null when the event is
     * first emitted by a generator; it is populated by the controller after the candidate
     * is persisted, before the event is forwarded to the replay sink. {@code resultId} is
     * the generation_result id populated at the same time; null when that write failed or
     * is not yet assigned.
     */
    record EndingProposed(AlternateEnding ending, Long candidateId, String resultId)
            implements GenerationEvent {
        EndingProposed(AlternateEnding ending) {
            this(ending, null, null);
        }

        EndingProposed(AlternateEnding ending, Long candidateId) {
            this(ending, candidateId, null);
        }
    }

    /**
     * Emitted by {@link WidePipelineOrchestrator} once after the final selection is complete,
     * carrying mechanism-diversity and ranker telemetry. Never forwarded to SSE clients directly;
     * the rankerOutcome is forwarded via {@link GenerationCompleted}.
     */
    record SelectionMetadata(int relaxedLimitCount, String returnedMechanisms,
                              String rankerOutcome, int rankerPoolCount)
            implements GenerationEvent {}

    /**
     * Emitted at stream end (before the stream closes) carrying the ranker execution outcome.
     * Forwarded to SSE clients as {@code event: done}.
     */
    record GenerationCompleted(String rankerOutcome) implements GenerationEvent {}
}
