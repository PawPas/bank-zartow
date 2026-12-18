package pl.bankzartow.post;

/**
 * Discriminated union of events emitted by {@link AlternateEndingsGenerator}.
 * The stream interleaves stage-transition signals with actual ending proposals.
 */
public sealed interface GenerationEvent {

    /** Emitted just before a pipeline stage begins. */
    record StageReached(String stageName) implements GenerationEvent {}

    /** Wraps one alternate ending proposal. */
    record EndingProposed(AlternateEnding ending) implements GenerationEvent {}
}
