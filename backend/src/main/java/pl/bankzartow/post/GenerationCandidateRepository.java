package pl.bankzartow.post;

import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface GenerationCandidateRepository extends JpaRepository<GenerationCandidate, Long> {

    @Modifying
    @Query("delete from GenerationCandidate c where c.createdAt < :threshold")
    int deleteByCreatedAtBefore(Instant threshold);

    List<GenerationCandidate> findByGenerationIdOrderByIdAsc(String generationId);

    List<GenerationCandidate> findByGenerationIdAndDismissedAtIsNullOrderByIdAsc(String generationId);
}
