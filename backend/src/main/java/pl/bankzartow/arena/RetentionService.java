package pl.bankzartow.arena;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.bankzartow.post.GenerationCandidateService;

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
 * <p>Called by {@link RetentionJob}; no production data is changed until deployment.
 */
@Service
class RetentionService {

    static final String ANONYMIZED_PLACEHOLDER = "[usunięto po okresie retencji]";

    static final String ARCHIVED_SETUP_GROUP = "[archived]";

    private final JokeCandidateRepository repository;
    private final JokeComparisonRepository comparisonRepository;
    private final GenerationCandidateService generationCandidateService;
    private final RetentionProperties properties;
    private final Clock clock;

    RetentionService(JokeCandidateRepository repository,
                     JokeComparisonRepository comparisonRepository,
                     GenerationCandidateService generationCandidateService,
                     RetentionProperties properties,
                     Clock clock) {
        this.repository = repository;
        this.comparisonRepository = comparisonRepository;
        this.generationCandidateService = generationCandidateService;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public void applyRetention() {
        Instant threshold = clock.instant().minus(properties.getRetentionDays(), ChronoUnit.DAYS);

        generationCandidateService.deleteOlderThan(threshold);

        // Classification must run after locking: a vote that finished while we waited
        // is visible in the next SQL statement under PostgreSQL READ COMMITTED.
        List<Long> expiredIds = repository.lockExpiredCandidates(threshold, ARCHIVED_SETUP_GROUP)
                .stream().map(JokeCandidate::getId).toList();
        if (expiredIds.isEmpty()) {
            return;
        }

        List<JokeCandidate> toDelete = repository.findEligibleForDeletion(expiredIds);
        if (!toDelete.isEmpty()) {
            repository.deleteAllInBatch(toDelete);
        }

        List<Long> toAnonymize = repository.findEligibleForAnonymization(expiredIds)
                .stream().map(JokeCandidate::getId).toList();
        if (!toAnonymize.isEmpty()) {
            comparisonRepository.redactSetupGroupForArchivedCandidates(toAnonymize);
            repository.anonymize(toAnonymize, ANONYMIZED_PLACEHOLDER, ARCHIVED_SETUP_GROUP);
        }
    }
}
