package pl.bankzartow.arena;

import java.util.List;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import pl.bankzartow.common.JokeDeletedEvent;

/**
 * Cleans up Arena data when a joke is deleted (T-127).
 *
 * <p>Runs synchronously in the same transaction as the deletion, so a failure here
 * rolls back the entire operation including the joke row itself.
 *
 * <p>PROMOTED candidates are included (unlike regular retention which skips them).
 * Without-history candidates are deleted; with-history candidates are anonymised so
 * ELO replay remains valid.
 *
 * <p>Deduplication note: a candidate's source_joke_id points to the first joke that
 * generated it. If two jokes share the same candidate text (content_hash dedup), deleting
 * the source joke removes or anonymises that candidate even if the duplicate joke survives.
 * This is an accepted limitation (see PR description).
 */
@Component("arenaJokeDeletionListener")
class JokeDeletionListener {

    private final JokeCandidateRepository candidateRepository;
    private final JokeComparisonRepository comparisonRepository;

    JokeDeletionListener(JokeCandidateRepository candidateRepository,
                         JokeComparisonRepository comparisonRepository) {
        this.candidateRepository = candidateRepository;
        this.comparisonRepository = comparisonRepository;
    }

    @EventListener
    void onJokeDeleted(JokeDeletedEvent event) {
        List<JokeCandidate> locked = candidateRepository.lockBySourceJokeId(event.jokeId());
        if (locked.isEmpty()) {
            return;
        }

        List<Long> lockedIds = locked.stream().map(JokeCandidate::getId).toList();

        List<JokeCandidate> toDelete = candidateRepository.findEligibleForDeletion(lockedIds);
        if (!toDelete.isEmpty()) {
            candidateRepository.deleteAllInBatch(toDelete);
        }

        List<Long> toAnonymize = candidateRepository.findEligibleForAnonymization(lockedIds)
                .stream().map(JokeCandidate::getId).toList();
        if (!toAnonymize.isEmpty()) {
            comparisonRepository.redactSetupGroupForArchivedCandidates(toAnonymize);
            candidateRepository.anonymize(toAnonymize,
                    RetentionService.ANONYMIZED_PLACEHOLDER, RetentionService.ARCHIVED_SETUP_GROUP);
        }
    }
}
