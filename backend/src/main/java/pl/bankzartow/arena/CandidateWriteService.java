package pl.bankzartow.arena;

import java.time.Instant;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists AI-generated proposals as {@link JokeCandidate} rows with idempotent semantics.
 *
 * <p>Idempotency: if a row with the same {@code (owner_user_id, content_hash)} already
 * exists (unique partial index from V6), the existing row is returned instead of raising
 * an error. This covers both retry scenarios and concurrent duplicate requests.
 *
 * <p>Content hash: {@code normalize(setup) + SEP + normalize(punchline)} where SEP is
 * U+001F (Unit Separator, ASCII 31). This character cannot appear in normalized text
 * (normalize = trim + lowercase + collapse whitespace) and is valid in PostgreSQL UTF-8
 * text columns (unlike U+0000 which PostgreSQL rejects). The intent from the task spec
 * is to use a separator that never appears in content; U+001F satisfies this.
 */
@Service
public class CandidateWriteService {

    private static final String LANGUAGE = "pl";

    private final JokeCandidateRepository repository;

    public CandidateWriteService(JokeCandidateRepository repository) {
        this.repository = repository;
    }

    /**
     * Saves a new {@link JokeCandidate} for the given proposal, or returns the existing one
     * when the same content hash is already present for this owner.
     *
     * <p>No outer transaction is assumed: each repository call runs in its own implicit
     * transaction so that a rolled-back save attempt does not taint the subsequent lookup.
     */
    public JokeCandidate saveOrFind(String ownerUserId, Long sourceJokeId,
                                    String setup, String punchline,
                                    String generationId, String model) {
        return saveOrFind(ownerUserId, sourceJokeId, setup, punchline, generationId, model, null);
    }

    public JokeCandidate saveOrFind(String ownerUserId, Long sourceJokeId,
                                    String setup, String punchline,
                                    String generationId, String model, String promptVersion) {
        String contentHash = computeContentHash(setup, punchline);
        String setupGroupId = computeSetupGroupId(setup);

        JokeCandidate candidate = new JokeCandidate(
                ownerUserId, sourceJokeId, setupGroupId, setup, punchline,
                LANGUAGE, CandidateOrigin.AI_GENERATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                generationId, model, promptVersion, contentHash, Instant.now());

        try {
            return repository.saveAndFlush(candidate);
        } catch (DataIntegrityViolationException e) {
            return repository.findByOwnerUserIdAndContentHash(ownerUserId, contentHash)
                    .orElseThrow(() -> new IllegalStateException(
                            "Candidate not found after content_hash constraint violation", e));
        }
    }

    /**
     * Called when a punchline or joke is explicitly saved to the bank.
     * Looks up an existing candidate by content hash (AI-generated from SSE) and returns it
     * — no new row. If none exists (manual entry, no prior SSE), creates a USER_CREATED candidate
     * with {@code contentHash=null} so it does not compete in the deduplication index.
     */
    @Transactional
    public JokeCandidate saveOrFindForBankEntry(String ownerUserId, Long sourceJokeId,
                                                 String setup, String punchline) {
        String contentHash = computeContentHash(setup, punchline);
        Optional<JokeCandidate> existing = repository.lockByOwnerAndContentHash(ownerUserId, contentHash);
        if (existing.isPresent()) {
            JokeCandidate candidate = existing.get();
            candidate.promote();
            return repository.save(candidate);
        }
        String setupGroupId = computeSetupGroupId(setup);
        JokeCandidate candidate = new JokeCandidate(
                ownerUserId, sourceJokeId, setupGroupId, setup, punchline,
                LANGUAGE, CandidateOrigin.USER_CREATED,
                CandidateVisibility.PRIVATE, CandidateStatus.PROMOTED,
                null, null, null, null, Instant.now());
        return repository.save(candidate);
    }

    public static String computeContentHash(String setup, String punchline) {
        // 0x1F = U+001F Unit Separator — a control char that cannot appear in normalized text
        // and is accepted by PostgreSQL UTF-8 text columns (unlike 0x00 which is rejected).
        char sep = 0x1F;
        return normalize(setup) + sep + normalize(punchline);
    }

    private static String computeSetupGroupId(String setup) {
        char sep = 0x1F;
        return normalize(setup) + sep + LANGUAGE;
    }

    private static String normalize(String text) {
        return text.trim().toLowerCase().replaceAll("\\s+", " ");
    }
}
