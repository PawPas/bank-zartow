package pl.bankzartow.common;

import java.util.Optional;

/**
 * Port for looking up a generation candidate's punchline text by id.
 * Implemented in the {@code post} package; injected into {@code joke} to avoid
 * a direct package cycle (post already imports joke).
 */
public interface GenerationCandidateLookup {

    /**
     * Returns the punchline text of the given generation candidate, or
     * {@link Optional#empty()} when the candidate no longer exists
     * (e.g. retention has cleaned it up).
     */
    Optional<String> findPunchlineContent(Long candidateId);
}
