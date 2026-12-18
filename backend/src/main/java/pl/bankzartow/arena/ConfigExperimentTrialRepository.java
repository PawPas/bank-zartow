package pl.bankzartow.arena;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ConfigExperimentTrialRepository extends JpaRepository<ConfigExperimentTrial, Long> {

    Optional<ConfigExperimentTrial> findByTrialId(UUID trialId);

    List<ConfigExperimentTrial> findByTrialIdIn(Collection<UUID> trialIds);

    List<ConfigExperimentTrial> findByOwnerUserId(String ownerUserId);
}
