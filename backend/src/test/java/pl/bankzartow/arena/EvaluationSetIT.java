package pl.bankzartow.arena;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import pl.bankzartow.TestcontainersConfiguration;

/**
 * Integration tests for EvaluationSetService (task T-059).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "app.post.anthropic.enabled=false")
class EvaluationSetIT {

    private static final String OWNER = "eval-test@example.com";
    private static final String OTHER_OWNER = "other-eval@example.com";
    private static final String SCOPE = "pl-jokes-v1";
    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");

    @Autowired
    private JokeCandidateRepository candidateRepository;
    @Autowired
    private JokeComparisonRepository comparisonRepository;
    @Autowired
    private EvaluationSetService evaluationSetService;

    @BeforeEach
    void clearData() {
        comparisonRepository.deleteAll();
        candidateRepository.deleteAll();
    }

    private long saveCandidate(String owner, String setup, String punchline, CandidateStatus status) {
        JokeCandidate c = new JokeCandidate(
                owner, null, "group-test",
                setup, punchline,
                "pl", CandidateOrigin.USER_CREATED,
                CandidateVisibility.PRIVATE, status,
                null, null, null, null, NOW);
        return candidateRepository.saveAndFlush(c).getId();
    }

    private void saveComparison(String owner, long aId, long bId, ArenaMode mode,
            String scope, ComparisonResult result) {
        comparisonRepository.saveAndFlush(new JokeComparison(
                UUID.randomUUID(), owner, aId, bId,
                mode, scope, "pl", null,
                result, null, NOW, "elo-v1"));
    }

    // -------------------------------------------------------------------------
    // only A_WINS and B_WINS are returned; EQUALLY_FUNNY/BOTH_UNFUNNY/SKIPPED are excluded

    @Test
    void returnsOnlyAWinsAndBWins() {
        long aId = saveCandidate(OWNER, "Setup A", "Punchline A", CandidateStatus.GENERATED);
        long bId = saveCandidate(OWNER, "Setup B", "Punchline B", CandidateStatus.GENERATED);
        long cId = saveCandidate(OWNER, "Setup C", "Punchline C", CandidateStatus.GENERATED);

        saveComparison(OWNER, aId, bId, ArenaMode.ARENA_JOKES, SCOPE, ComparisonResult.A_WINS);
        saveComparison(OWNER, bId, cId, ArenaMode.ARENA_JOKES, SCOPE, ComparisonResult.B_WINS);
        saveComparison(OWNER, aId, cId, ArenaMode.ARENA_JOKES, SCOPE, ComparisonResult.EQUALLY_FUNNY);
        saveComparison(OWNER, bId, aId, ArenaMode.ARENA_JOKES, SCOPE, ComparisonResult.BOTH_UNFUNNY);
        saveComparison(OWNER, cId, bId, ArenaMode.ARENA_JOKES, SCOPE, ComparisonResult.SKIPPED);

        List<EvaluationPair> pairs = evaluationSetService.readResolvedComparisons(
                OWNER, ArenaMode.ARENA_JOKES, SCOPE);

        assertThat(pairs).hasSize(2);
        assertThat(pairs).extracting(EvaluationPair::result)
                .containsExactlyInAnyOrder(ComparisonResult.A_WINS, ComparisonResult.B_WINS);
    }

    // -------------------------------------------------------------------------
    // comparison with a deleted candidate (no row in joke_candidate) is skipped

    @Test
    void skipsComparisonWithDeletedCandidate() {
        long aId = saveCandidate(OWNER, "Setup A", "Punchline A", CandidateStatus.GENERATED);
        long bId = saveCandidate(OWNER, "Setup B", "Punchline B", CandidateStatus.GENERATED);
        long cId = saveCandidate(OWNER, "Setup C", "Punchline C", CandidateStatus.GENERATED);

        // normal comparison — should be included
        saveComparison(OWNER, aId, bId, ArenaMode.ARENA_JOKES, SCOPE, ComparisonResult.A_WINS);

        // delete candidate C, then record a comparison referencing the now-absent id (no FK)
        candidateRepository.deleteById(cId);
        saveComparison(OWNER, aId, cId, ArenaMode.ARENA_JOKES, SCOPE, ComparisonResult.A_WINS);

        List<EvaluationPair> pairs = evaluationSetService.readResolvedComparisons(
                OWNER, ArenaMode.ARENA_JOKES, SCOPE);

        assertThat(pairs).hasSize(1);
        assertThat(pairs.get(0).result()).isEqualTo(ComparisonResult.A_WINS);
        assertThat(pairs.get(0).aSetup()).isEqualTo("Setup A");
    }

    // -------------------------------------------------------------------------
    // comparison with an ARCHIVED candidate (anonymised by retention) is skipped

    @Test
    void skipsComparisonWithArchivedCandidate() {
        long aId = saveCandidate(OWNER, "Setup A", "Punchline A", CandidateStatus.GENERATED);
        long bId = saveCandidate(OWNER, "Setup B", "Punchline B", CandidateStatus.GENERATED);
        long archId = saveCandidate(OWNER, "[usunięto po okresie retencji]",
                "[usunięto po okresie retencji]", CandidateStatus.ARCHIVED);

        // normal comparison — should be included
        saveComparison(OWNER, aId, bId, ArenaMode.ARENA_JOKES, SCOPE, ComparisonResult.B_WINS);
        // comparison with ARCHIVED candidate — should be excluded
        saveComparison(OWNER, aId, archId, ArenaMode.ARENA_JOKES, SCOPE, ComparisonResult.A_WINS);

        List<EvaluationPair> pairs = evaluationSetService.readResolvedComparisons(
                OWNER, ArenaMode.ARENA_JOKES, SCOPE);

        assertThat(pairs).hasSize(1);
        assertThat(pairs.get(0).result()).isEqualTo(ComparisonResult.B_WINS);
    }

    // -------------------------------------------------------------------------
    // PROMOTED and GENERATED candidates are included (not touched by retention)

    @Test
    void includesPromotedAndGeneratedCandidates() {
        long generatedId = saveCandidate(OWNER, "Setup G", "Punchline G", CandidateStatus.GENERATED);
        long promotedId = saveCandidate(OWNER, "Setup P", "Punchline P", CandidateStatus.PROMOTED);

        saveComparison(OWNER, generatedId, promotedId, ArenaMode.ARENA_JOKES, SCOPE, ComparisonResult.A_WINS);

        List<EvaluationPair> pairs = evaluationSetService.readResolvedComparisons(
                OWNER, ArenaMode.ARENA_JOKES, SCOPE);

        assertThat(pairs).hasSize(1);
        assertThat(pairs.get(0).aSetup()).isEqualTo("Setup G");
        assertThat(pairs.get(0).bSetup()).isEqualTo("Setup P");
    }

    // -------------------------------------------------------------------------
    // comparisons from a different ArenaMode do not bleed into the results

    @Test
    void filtersByArenaMode() {
        long aId = saveCandidate(OWNER, "Setup A", "Punchline A", CandidateStatus.GENERATED);
        long bId = saveCandidate(OWNER, "Setup B", "Punchline B", CandidateStatus.GENERATED);

        saveComparison(OWNER, aId, bId, ArenaMode.ARENA_JOKES, SCOPE, ComparisonResult.A_WINS);
        saveComparison(OWNER, aId, bId, ArenaMode.ARENA_PUNCHLINES, SCOPE, ComparisonResult.B_WINS);

        List<EvaluationPair> jokePairs = evaluationSetService.readResolvedComparisons(
                OWNER, ArenaMode.ARENA_JOKES, SCOPE);
        List<EvaluationPair> punchlinePairs = evaluationSetService.readResolvedComparisons(
                OWNER, ArenaMode.ARENA_PUNCHLINES, SCOPE);

        assertThat(jokePairs).hasSize(1);
        assertThat(jokePairs.get(0).result()).isEqualTo(ComparisonResult.A_WINS);
        assertThat(punchlinePairs).hasSize(1);
        assertThat(punchlinePairs.get(0).result()).isEqualTo(ComparisonResult.B_WINS);
    }

    // -------------------------------------------------------------------------
    // comparisons belonging to a different owner are not visible

    @Test
    void ownerIsolationHidesOtherUsersData() {
        long aId = saveCandidate(OWNER, "Setup A", "Punchline A", CandidateStatus.GENERATED);
        long bId = saveCandidate(OWNER, "Setup B", "Punchline B", CandidateStatus.GENERATED);
        long othA = saveCandidate(OTHER_OWNER, "Other A", "Other PA", CandidateStatus.GENERATED);
        long othB = saveCandidate(OTHER_OWNER, "Other B", "Other PB", CandidateStatus.GENERATED);

        saveComparison(OWNER, aId, bId, ArenaMode.ARENA_JOKES, SCOPE, ComparisonResult.A_WINS);
        saveComparison(OTHER_OWNER, othA, othB, ArenaMode.ARENA_JOKES, SCOPE, ComparisonResult.B_WINS);

        List<EvaluationPair> pairs = evaluationSetService.readResolvedComparisons(
                OWNER, ArenaMode.ARENA_JOKES, SCOPE);

        assertThat(pairs).hasSize(1);
        assertThat(pairs.get(0).aSetup()).isEqualTo("Setup A");
    }

    // -------------------------------------------------------------------------
    // returned EvaluationPair contains the correct content snapshot

    @Test
    void returnedPairContainsCorrectContentSnapshot() {
        long aId = saveCandidate(OWNER, "Wstep A", "Puenta A", CandidateStatus.GENERATED);
        long bId = saveCandidate(OWNER, "Wstep B", "Puenta B", CandidateStatus.GENERATED);
        UUID duelId = UUID.randomUUID();
        comparisonRepository.saveAndFlush(new JokeComparison(
                duelId, OWNER, aId, bId,
                ArenaMode.ARENA_JOKES, SCOPE, "pl", null,
                ComparisonResult.A_WINS, null, NOW, "elo-v1"));

        List<EvaluationPair> pairs = evaluationSetService.readResolvedComparisons(
                OWNER, ArenaMode.ARENA_JOKES, SCOPE);

        assertThat(pairs).hasSize(1);
        EvaluationPair p = pairs.get(0);
        assertThat(p.duelId()).isEqualTo(duelId);
        assertThat(p.aSetup()).isEqualTo("Wstep A");
        assertThat(p.aPunchline()).isEqualTo("Puenta A");
        assertThat(p.bSetup()).isEqualTo("Wstep B");
        assertThat(p.bPunchline()).isEqualTo("Puenta B");
        assertThat(p.result()).isEqualTo(ComparisonResult.A_WINS);
        assertThat(p.arenaMode()).isEqualTo(ArenaMode.ARENA_JOKES);
        assertThat(p.rankingScope()).isEqualTo(SCOPE);
        assertThat(p.createdAt()).isEqualTo(NOW);
    }
}
