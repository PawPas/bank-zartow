package pl.bankzartow.post;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface GenerationResultRepository extends JpaRepository<GenerationResult, UUID> {

    List<GenerationResult> findByGenerationIdOrderByPosition(String generationId);

    Optional<GenerationResult> findByGenerationIdAndCandidateId(String generationId, long candidateId);
}
