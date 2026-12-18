package pl.bankzartow.arena;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JokeComparisonRepository extends JpaRepository<JokeComparison, Long> {

    /** Historical ARENA_JOKES votes copied candidate A's text-bearing group key. */
    @Modifying
    @Query("UPDATE JokeComparison c SET c.setupGroupId = NULL WHERE c.candidateAId IN :ids")
    void redactSetupGroupForArchivedCandidates(@Param("ids") List<Long> ids);

    Optional<JokeComparison> findByDuelId(UUID duelId);

    List<JokeComparison> findByDuelIdIn(Collection<UUID> duelIds);

    List<JokeComparison> findByOwnerUserIdAndRankingScopeOrderBySequenceAsc(
            String ownerUserId, String rankingScope);

    List<JokeComparison> findByOwnerUserIdAndArenaModeAndRankingScopeAndResultIn(
            String ownerUserId, ArenaMode arenaMode, String rankingScope,
            Collection<ComparisonResult> results);
}
