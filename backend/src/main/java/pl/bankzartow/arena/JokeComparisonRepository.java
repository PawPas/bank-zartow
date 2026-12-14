package pl.bankzartow.arena;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JokeComparisonRepository extends JpaRepository<JokeComparison, Long> {

    Optional<JokeComparison> findByDuelId(UUID duelId);

    List<JokeComparison> findByOwnerUserIdAndRankingScopeOrderBySequenceAsc(
            String ownerUserId, String rankingScope);
}
