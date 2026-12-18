package pl.bankzartow.arena;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for ConfigExperimentReportService (T-061).
 *
 * <p>Verifies that the report denominator includes only A_WINS / B_WINS comparisons and
 * that remises, "obie słabe", IDENTICAL, missing results, and pending votes are reported
 * separately and excluded from win-rate calculations.
 */
class ConfigExperimentReportTest {

    private static final String OWNER = "report-test@example.com";

    private final ConfigExperimentResultRepository resultRepo = mock(ConfigExperimentResultRepository.class);
    private final ConfigExperimentTrialRepository trialRepo = mock(ConfigExperimentTrialRepository.class);
    private final JokeComparisonRepository compRepo = mock(JokeComparisonRepository.class);

    private final ConfigExperimentReportService service =
            new ConfigExperimentReportService(resultRepo, trialRepo, compRepo);

    // -------------------------------------------------------------------------
    // Helper factories

    private ConfigExperimentTrial trial(UUID id, String label) {
        ConfigExperimentTrial t = new ConfigExperimentTrial();
        t.setTrialId(id);
        t.setOwnerUserId(OWNER);
        t.setIntroHash("intro");
        t.setOriginalPunchlineHash("orig");
        t.setConfigLabel(label);
        t.setStatus(ConfigExperimentTrialStatus.COMPLETED);
        t.setCreatedAt(Instant.now());
        return t;
    }

    private ConfigExperimentResult identicalResult(UUID trialAId, UUID trialBId) {
        ConfigExperimentResult r = new ConfigExperimentResult();
        r.setTrialAId(trialAId);
        r.setTrialBId(trialBId);
        r.setOwnerUserId(OWNER);
        r.setStatus(ConfigExperimentResultStatus.IDENTICAL);
        r.setCreatedAt(Instant.now());
        return r;
    }

    private ConfigExperimentResult pendingResult(UUID trialAId, UUID trialBId,
                                                   UUID duelId, boolean configAInSlotA) {
        ConfigExperimentResult r = new ConfigExperimentResult();
        r.setTrialAId(trialAId);
        r.setTrialBId(trialBId);
        r.setOwnerUserId(OWNER);
        r.setStatus(ConfigExperimentResultStatus.PENDING_VOTE);
        r.setDuelId(duelId);
        r.setConfigAInDuelSlotA(configAInSlotA);
        r.setCreatedAt(Instant.now());
        return r;
    }

    private JokeComparison comparison(UUID duelId, ComparisonResult result) {
        return new JokeComparison(
                duelId, OWNER, 1L, 2L,
                ArenaMode.ARENA_PUNCHLINES, "pl-punchlines-v1", "pl", "group",
                result, null, Instant.now(), "elo-v1");
    }

    // -------------------------------------------------------------------------
    // No results → empty report

    @Test
    void emptyReportWhenNoResults() {
        when(resultRepo.findByOwnerUserId(OWNER)).thenReturn(Collections.emptyList());
        when(trialRepo.findByTrialIdIn(Collections.emptyList())).thenReturn(Collections.emptyList());
        when(compRepo.findByDuelIdIn(Collections.emptyList())).thenReturn(Collections.emptyList());

        ConfigExperimentReportDto report = service.getReport(OWNER);

        assertThat(report.totalDecided()).isZero();
        assertThat(report.totalIdentical()).isZero();
        assertThat(report.totalPendingVote()).isZero();
        assertThat(report.winsPerLabel()).isEmpty();
        assertThat(report.winRatePerLabel()).isEmpty();
    }

    // -------------------------------------------------------------------------
    // IDENTICAL results excluded from denominator

    @Test
    void identicalResultsExcludedFromDenominator() {
        UUID tA = UUID.randomUUID();
        UUID tB = UUID.randomUUID();
        ConfigExperimentResult r = identicalResult(tA, tB);
        when(resultRepo.findByOwnerUserId(OWNER)).thenReturn(List.of(r));
        when(trialRepo.findByTrialIdIn(List.of(tA, tB))).thenReturn(Collections.emptyList());
        when(compRepo.findByDuelIdIn(Collections.emptyList())).thenReturn(Collections.emptyList());

        ConfigExperimentReportDto report = service.getReport(OWNER);

        assertThat(report.totalIdentical()).isEqualTo(1);
        assertThat(report.totalDecided()).isZero();
        assertThat(report.winRatePerLabel()).isEmpty();
    }

    // -------------------------------------------------------------------------
    // Pending vote (no comparison yet) excluded from denominator

    @Test
    void pendingVoteExcludedFromDenominator() {
        UUID tA = UUID.randomUUID();
        UUID tB = UUID.randomUUID();
        UUID duelId = UUID.randomUUID();
        ConfigExperimentResult r = pendingResult(tA, tB, duelId, true);
        when(resultRepo.findByOwnerUserId(OWNER)).thenReturn(List.of(r));
        when(trialRepo.findByTrialIdIn(anyList())).thenReturn(Collections.emptyList());
        when(compRepo.findByDuelIdIn(anyList())).thenReturn(Collections.emptyList());

        ConfigExperimentReportDto report = service.getReport(OWNER);

        assertThat(report.totalPendingVote()).isEqualTo(1);
        assertThat(report.totalDecided()).isZero();
        assertThat(report.winRatePerLabel()).isEmpty();
    }

    // -------------------------------------------------------------------------
    // Remis (EQUALLY_FUNNY) excluded from denominator

    @Test
    void drawsExcludedFromDenominator() {
        UUID tA = UUID.randomUUID();
        UUID tB = UUID.randomUUID();
        UUID duelId = UUID.randomUUID();
        ConfigExperimentResult r = pendingResult(tA, tB, duelId, true);
        when(resultRepo.findByOwnerUserId(OWNER)).thenReturn(List.of(r));
        when(trialRepo.findByTrialIdIn(anyList())).thenReturn(Collections.emptyList());
        when(compRepo.findByDuelIdIn(anyList()))
                .thenReturn(List.of(comparison(duelId, ComparisonResult.EQUALLY_FUNNY)));

        ConfigExperimentReportDto report = service.getReport(OWNER);

        assertThat(report.totalDraw()).isEqualTo(1);
        assertThat(report.totalDecided()).isZero();
        assertThat(report.winRatePerLabel()).isEmpty();
    }

    // -------------------------------------------------------------------------
    // "Obie słabe" (BOTH_UNFUNNY) excluded from denominator

    @Test
    void bothUnfunnyExcludedFromDenominator() {
        UUID tA = UUID.randomUUID();
        UUID tB = UUID.randomUUID();
        UUID duelId = UUID.randomUUID();
        ConfigExperimentResult r = pendingResult(tA, tB, duelId, true);
        when(resultRepo.findByOwnerUserId(OWNER)).thenReturn(List.of(r));
        when(trialRepo.findByTrialIdIn(anyList())).thenReturn(Collections.emptyList());
        when(compRepo.findByDuelIdIn(anyList()))
                .thenReturn(List.of(comparison(duelId, ComparisonResult.BOTH_UNFUNNY)));

        ConfigExperimentReportDto report = service.getReport(OWNER);

        assertThat(report.totalBothUnfunny()).isEqualTo(1);
        assertThat(report.totalDecided()).isZero();
        assertThat(report.winRatePerLabel()).isEmpty();
    }

    // -------------------------------------------------------------------------
    // SKIPPED (missing result) excluded from denominator

    @Test
    void skippedExcludedFromDenominator() {
        UUID tA = UUID.randomUUID();
        UUID tB = UUID.randomUUID();
        UUID duelId = UUID.randomUUID();
        ConfigExperimentResult r = pendingResult(tA, tB, duelId, true);
        when(resultRepo.findByOwnerUserId(OWNER)).thenReturn(List.of(r));
        when(trialRepo.findByTrialIdIn(anyList())).thenReturn(Collections.emptyList());
        when(compRepo.findByDuelIdIn(anyList()))
                .thenReturn(List.of(comparison(duelId, ComparisonResult.SKIPPED)));

        ConfigExperimentReportDto report = service.getReport(OWNER);

        assertThat(report.totalMissingResult()).isEqualTo(1);
        assertThat(report.totalDecided()).isZero();
        assertThat(report.winRatePerLabel()).isEmpty();
    }

    // -------------------------------------------------------------------------
    // A_WINS counted for the correct config label (configAInDuelSlotA = true)

    @Test
    void aWinsAttributedToConfigAWhenConfigAIsInSlotA() {
        UUID tA = UUID.randomUUID();
        UUID tB = UUID.randomUUID();
        UUID duelId = UUID.randomUUID();

        ConfigExperimentTrial tA_entity = trial(tA, "config-classic");
        ConfigExperimentTrial tB_entity = trial(tB, "config-wide");
        ConfigExperimentResult r = pendingResult(tA, tB, duelId, true);  // config-a in slot A

        when(resultRepo.findByOwnerUserId(OWNER)).thenReturn(List.of(r));
        when(trialRepo.findByTrialIdIn(anyList()))
                .thenReturn(List.of(tA_entity, tB_entity));
        when(compRepo.findByDuelIdIn(anyList()))
                .thenReturn(List.of(comparison(duelId, ComparisonResult.A_WINS)));

        ConfigExperimentReportDto report = service.getReport(OWNER);

        assertThat(report.totalDecided()).isEqualTo(1);
        assertThat(report.winsPerLabel()).containsEntry("config-classic", 1);
        assertThat(report.winRatePerLabel()).containsEntry("config-classic", 1.0);
        assertThat(report.winsPerLabel()).doesNotContainKey("config-wide");
    }

    // -------------------------------------------------------------------------
    // B_WINS attributed to config A when config A is in slot B (configAInDuelSlotA = false)

    @Test
    void bWinsAttributedToConfigAWhenConfigAIsInSlotB() {
        UUID tA = UUID.randomUUID();
        UUID tB = UUID.randomUUID();
        UUID duelId = UUID.randomUUID();

        ConfigExperimentTrial tA_entity = trial(tA, "config-classic");
        ConfigExperimentTrial tB_entity = trial(tB, "config-wide");
        ConfigExperimentResult r = pendingResult(tA, tB, duelId, false);  // config-a in slot B

        when(resultRepo.findByOwnerUserId(OWNER)).thenReturn(List.of(r));
        when(trialRepo.findByTrialIdIn(anyList()))
                .thenReturn(List.of(tA_entity, tB_entity));
        when(compRepo.findByDuelIdIn(anyList()))
                .thenReturn(List.of(comparison(duelId, ComparisonResult.B_WINS)));

        ConfigExperimentReportDto report = service.getReport(OWNER);

        assertThat(report.totalDecided()).isEqualTo(1);
        assertThat(report.winsPerLabel()).containsEntry("config-classic", 1);
        assertThat(report.winsPerLabel()).doesNotContainKey("config-wide");
    }

    // -------------------------------------------------------------------------
    // Win rate is computed only over decided comparisons

    @Test
    void winRateIsComputedOverDecidedComparisonsOnly() {
        // 2 results: one A_WINS for config-classic, one EQUALLY_FUNNY
        UUID tA1 = UUID.randomUUID();
        UUID tB1 = UUID.randomUUID();
        UUID duel1 = UUID.randomUUID();
        UUID tA2 = UUID.randomUUID();
        UUID tB2 = UUID.randomUUID();
        UUID duel2 = UUID.randomUUID();

        ConfigExperimentTrial trialA1 = trial(tA1, "config-classic");
        ConfigExperimentTrial trialB1 = trial(tB1, "config-wide");
        ConfigExperimentTrial trialA2 = trial(tA2, "config-classic");
        ConfigExperimentTrial trialB2 = trial(tB2, "config-wide");

        ConfigExperimentResult r1 = pendingResult(tA1, tB1, duel1, true);
        ConfigExperimentResult r2 = pendingResult(tA2, tB2, duel2, true);

        when(resultRepo.findByOwnerUserId(OWNER)).thenReturn(List.of(r1, r2));
        when(trialRepo.findByTrialIdIn(anyList()))
                .thenReturn(List.of(trialA1, trialB1, trialA2, trialB2));
        when(compRepo.findByDuelIdIn(anyList()))
                .thenReturn(List.of(
                        comparison(duel1, ComparisonResult.A_WINS),
                        comparison(duel2, ComparisonResult.EQUALLY_FUNNY)));

        ConfigExperimentReportDto report = service.getReport(OWNER);

        // denominator = 1 (only the A_WINS result)
        assertThat(report.totalDecided()).isEqualTo(1);
        assertThat(report.totalDraw()).isEqualTo(1);
        assertThat(report.winRatePerLabel()).containsEntry("config-classic", 1.0);
    }

    // -------------------------------------------------------------------------
    // All exclusions in a mixed report

    @Test
    void mixedReportExcludesAllNonDecidedFromDenominator() {
        UUID tA = UUID.randomUUID();
        UUID tB = UUID.randomUUID();
        UUID duelIdWin = UUID.randomUUID();
        UUID duelIdDraw = UUID.randomUUID();
        UUID duelIdUnfunny = UUID.randomUUID();
        UUID duelIdSkipped = UUID.randomUUID();
        UUID duelIdPending = UUID.randomUUID();

        ConfigExperimentTrial trialA = trial(tA, "label-a");
        ConfigExperimentTrial trialB = trial(tB, "label-b");

        ConfigExperimentResult identical = identicalResult(UUID.randomUUID(), UUID.randomUUID());
        ConfigExperimentResult win = pendingResult(tA, tB, duelIdWin, true);
        ConfigExperimentResult draw = pendingResult(UUID.randomUUID(), UUID.randomUUID(), duelIdDraw, true);
        ConfigExperimentResult unfunny = pendingResult(UUID.randomUUID(), UUID.randomUUID(), duelIdUnfunny, true);
        ConfigExperimentResult skipped = pendingResult(UUID.randomUUID(), UUID.randomUUID(), duelIdSkipped, true);
        ConfigExperimentResult pending = pendingResult(UUID.randomUUID(), UUID.randomUUID(), duelIdPending, true);

        when(resultRepo.findByOwnerUserId(OWNER))
                .thenReturn(List.of(identical, win, draw, unfunny, skipped, pending));
        when(trialRepo.findByTrialIdIn(anyList()))
                .thenReturn(List.of(trialA, trialB));
        when(compRepo.findByDuelIdIn(anyList()))
                .thenReturn(List.of(
                        comparison(duelIdWin, ComparisonResult.A_WINS),
                        comparison(duelIdDraw, ComparisonResult.EQUALLY_FUNNY),
                        comparison(duelIdUnfunny, ComparisonResult.BOTH_UNFUNNY),
                        comparison(duelIdSkipped, ComparisonResult.SKIPPED)));
        // duelIdPending has no comparison (still PENDING_VOTE)

        ConfigExperimentReportDto report = service.getReport(OWNER);

        assertThat(report.totalDecided()).as("only A_WINS counts").isEqualTo(1);
        assertThat(report.totalIdentical()).isEqualTo(1);
        assertThat(report.totalDraw()).isEqualTo(1);
        assertThat(report.totalBothUnfunny()).isEqualTo(1);
        assertThat(report.totalMissingResult()).isEqualTo(1);
        assertThat(report.totalPendingVote()).isEqualTo(1);
        assertThat(report.winsPerLabel()).containsOnlyKeys("label-a");
        assertThat(report.winRatePerLabel()).containsEntry("label-a", 1.0);
    }
}
