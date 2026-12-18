package pl.bankzartow.arena;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ConfigExperimentOccurrenceRepository extends JpaRepository<ConfigExperimentOccurrence, Long> {

    List<ConfigExperimentOccurrence> findByTrialIdOrderByPositionAsc(UUID trialId);

    Optional<ConfigExperimentOccurrence> findFirstByTrialIdOrderByPositionAsc(UUID trialId);
}
