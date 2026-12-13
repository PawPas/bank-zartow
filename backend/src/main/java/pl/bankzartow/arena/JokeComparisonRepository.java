package pl.bankzartow.arena;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JokeComparisonRepository extends JpaRepository<JokeComparison, Long> {

    Optional<JokeComparison> findByDuelId(UUID duelId);
}
