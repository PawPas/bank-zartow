package pl.bankzartow.arena;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ConfigExperimentResultRepository extends JpaRepository<ConfigExperimentResult, Long> {

    List<ConfigExperimentResult> findByOwnerUserId(String ownerUserId);

    Optional<ConfigExperimentResult> findByTrialAIdAndTrialBId(UUID trialAId, UUID trialBId);

    boolean existsByTrialAIdAndTrialBId(UUID trialAId, UUID trialBId);
}
