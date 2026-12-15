package pl.bankzartow.arena;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Enforces the Arena candidate retention policy (D-AR-5, task T-049).
 *
 * <p>Three categories:
 * <ul>
 *   <li>PROMOTED — never touched, regardless of age.</li>
 *   <li>Non-PROMOTED, older than {@code retentionDays}, no joke_comparison reference
 *       — deleted (category 2).</li>
 *   <li>Non-PROMOTED, older than {@code retentionDays}, referenced by joke_comparison
 *       — setup/punchline replaced with a fixed placeholder, status set to ARCHIVED
 *       so the row survives as a tombstone for ranking integrity (category 3).</li>
 * </ul>
 *
 * <p>user_joke_rating rows are intentionally untouched: they reference candidate_id,
 * not content, so rating integrity (ELO replay) is preserved after anonymization.
 *
 * <p>No scheduler is wired here; the caller decides when to invoke {@link #applyRetention()}.
 */
@Service
class RetentionService {

    static final String ANONYMIZED_PLACEHOLDER = "[usunięto po okresie retencji]";

    private final JokeCandidateRepository repository;
    private final RetentionProperties properties;
    private final Clock clock;

    RetentionService(JokeCandidateRepository repository,
                     RetentionProperties properties,
                     Clock clock) {
        this.repository = repository;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public void applyRetention() {
        Instant threshold = clock.instant().minus(properties.getRetentionDays(), ChronoUnit.DAYS);

        List<JokeCandidate> toDelete = repository.findEligibleForDeletion(threshold);
        if (!toDelete.isEmpty()) {
            repository.deleteAllInBatch(toDelete);
        }

        List<Long> toAnonymize = repository.findEligibleForAnonymization(threshold)
                .stream().map(JokeCandidate::getId).toList();
        if (!toAnonymize.isEmpty()) {
            repository.anonymize(toAnonymize, ANONYMIZED_PLACEHOLDER);
        }
    }
}
