package pl.bankzartow.post;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LlmCallRepository extends JpaRepository<LlmCall, Long> {

    List<LlmCall> findByGenerationId(String generationId);
}
