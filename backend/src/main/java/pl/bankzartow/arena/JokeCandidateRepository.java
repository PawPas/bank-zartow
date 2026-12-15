package pl.bankzartow.arena;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JokeCandidateRepository extends JpaRepository<JokeCandidate, Long> {

    List<JokeCandidate> findByOwnerUserId(String ownerUserId);

    List<JokeCandidate> findByOwnerUserIdAndLanguage(String ownerUserId, String language);

    Optional<JokeCandidate> findByOwnerUserIdAndContentHash(String ownerUserId, String contentHash);

    /** Category 2: non-PROMOTED, older than threshold, with no joke_comparison reference. */
    @Query("""
            SELECT c FROM JokeCandidate c
            WHERE c.status <> pl.bankzartow.arena.CandidateStatus.PROMOTED
              AND c.createdAt < :threshold
              AND NOT EXISTS (
                SELECT 1 FROM JokeComparison jc
                WHERE jc.candidateAId = c.id OR jc.candidateBId = c.id
              )
            """)
    List<JokeCandidate> findEligibleForDeletion(@Param("threshold") Instant threshold);

    /** Category 3: non-PROMOTED, older than threshold, referenced by at least one joke_comparison. */
    @Query("""
            SELECT c FROM JokeCandidate c
            WHERE c.status <> pl.bankzartow.arena.CandidateStatus.PROMOTED
              AND c.createdAt < :threshold
              AND EXISTS (
                SELECT 1 FROM JokeComparison jc
                WHERE jc.candidateAId = c.id OR jc.candidateBId = c.id
              )
            """)
    List<JokeCandidate> findEligibleForAnonymization(@Param("threshold") Instant threshold);

    /**
     * Overwrites setup and punchline with a fixed placeholder and sets status=ARCHIVED.
     * Uses an explicit JPQL UPDATE to bypass the updatable=false mapping on those columns.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE JokeCandidate c
            SET c.setup = :placeholder,
                c.punchline = :placeholder,
                c.status = pl.bankzartow.arena.CandidateStatus.ARCHIVED
            WHERE c.id IN :ids
            """)
    void anonymize(@Param("ids") List<Long> ids, @Param("placeholder") String placeholder);
}
