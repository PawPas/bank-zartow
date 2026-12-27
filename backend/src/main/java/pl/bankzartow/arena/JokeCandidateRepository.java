package pl.bankzartow.arena;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JokeCandidateRepository extends JpaRepository<JokeCandidate, Long> {

    List<JokeCandidate> findByOwnerUserId(String ownerUserId);

    List<JokeCandidate> findByOwnerUserIdAndLanguage(String ownerUserId, String language);

    Optional<JokeCandidate> findByOwnerUserIdAndContentHash(String ownerUserId, String contentHash);

    List<JokeCandidate> findByGenerationIdOrderById(String generationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM JokeCandidate c WHERE c.id IN :ids ORDER BY c.id")
    List<JokeCandidate> lockCandidates(@Param("ids") List<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM JokeCandidate c WHERE c.ownerUserId = :owner AND c.contentHash = :hash")
    Optional<JokeCandidate> lockByOwnerAndContentHash(@Param("owner") String ownerUserId,
                                                     @Param("hash") String contentHash);

    /** Lock all candidates from a deleted source joke, including PROMOTED, in id order. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM JokeCandidate c WHERE c.sourceJokeId = :jokeId ORDER BY c.id")
    List<JokeCandidate> lockBySourceJokeId(@Param("jokeId") Long jokeId);

    /** Lock in the same order as votes before deciding whether history exists. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT c FROM JokeCandidate c
            WHERE c.createdAt <= :threshold
              AND c.status <> pl.bankzartow.arena.CandidateStatus.PROMOTED
              AND (c.status <> pl.bankzartow.arena.CandidateStatus.ARCHIVED
                OR c.contentHash IS NOT NULL OR c.setupGroupId <> :archivedGroup)
            ORDER BY c.id
            """)
    List<JokeCandidate> lockExpiredCandidates(@Param("threshold") Instant threshold,
                                              @Param("archivedGroup") String archivedGroup);

    /** Category 2: non-PROMOTED, older than threshold, with no joke_comparison reference. */
    @Query("""
            SELECT c FROM JokeCandidate c
            WHERE c.id IN :ids
              AND NOT EXISTS (
                SELECT 1 FROM JokeComparison jc
                WHERE jc.candidateAId = c.id OR jc.candidateBId = c.id
              )
            """)
    List<JokeCandidate> findEligibleForDeletion(@Param("ids") List<Long> ids);

    /** Category 3: non-PROMOTED, older than threshold, referenced by at least one joke_comparison. */
    @Query("""
            SELECT c FROM JokeCandidate c
            WHERE c.id IN :ids
              AND EXISTS (
                SELECT 1 FROM JokeComparison jc
                WHERE jc.candidateAId = c.id OR jc.candidateBId = c.id
              )
            """)
    List<JokeCandidate> findEligibleForAnonymization(@Param("ids") List<Long> ids);

    /**
     * Scrubs display text and both text-bearing keys while preserving candidate identity.
     * Uses an explicit JPQL UPDATE to bypass the updatable=false mapping on those columns.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE JokeCandidate c
            SET c.setup = :placeholder,
                c.punchline = :placeholder,
                c.contentHash = NULL,
                c.setupGroupId = :archivedGroup,
                c.status = pl.bankzartow.arena.CandidateStatus.ARCHIVED
            WHERE c.id IN :ids
            """)
    void anonymize(@Param("ids") List<Long> ids, @Param("placeholder") String placeholder,
                   @Param("archivedGroup") String archivedGroup);
}
