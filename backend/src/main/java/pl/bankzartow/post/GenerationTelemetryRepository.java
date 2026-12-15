package pl.bankzartow.post;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GenerationTelemetryRepository extends JpaRepository<GenerationTelemetry, Long> {

    Optional<GenerationTelemetry> findByGenerationId(String generationId);
}
