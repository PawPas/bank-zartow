package pl.bankzartow.post;

import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LlmCallRepository extends JpaRepository<LlmCall, Long> {

    List<LlmCall> findByGenerationId(String generationId);

    List<LlmCall> findByRoleAndCreatedAtBetween(String role, Instant from, Instant to);

    List<LlmCall> findByCreatedAtGreaterThanEqual(Instant monthStart);
}
