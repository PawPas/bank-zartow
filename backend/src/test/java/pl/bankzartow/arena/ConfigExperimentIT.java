package pl.bankzartow.arena;

import static org.assertj.core.api.Assertions.assertThat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import pl.bankzartow.TestcontainersConfiguration;

/**
 * Integration tests for ConfigExperimentService (T-061).
 *
 * <p>Covers all required test cases:
 * (a) shared first candidate → IDENTICAL, no duel, no Elo change
 * (b) generation error → trial has ERROR status and no occurrences
 * (c) changed original punchline → different input hash → no comparison created
 * (+) occurrence insertion preserves position order even with deduplicated candidates
 * (+) slot randomisation
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "app.post.anthropic.enabled=false")
class ConfigExperimentIT {

    private static final String OWNER = "experiment-test@example.com";
    private static final String SETUP = "Dlaczego pingwin nie lata?";
    private static final String ORIG_PUNCHLINE = "Bo skrzydła ma za krótkie.";
    private static final String GEN_ID = "gen-test-1";

    @Autowired ConfigExperimentService experimentService;
    @Autowired ConfigExperimentTrialRepository trialRepository;
    @Autowired ConfigExperimentOccurrenceRepository occurrenceRepository;
    @Autowired ConfigExperimentResultRepository resultRepository;
    @Autowired CandidateWriteService candidateWriteService;
    @Autowired ArenaDuelRepository duelRepository;
    @Autowired JokeComparisonRepository comparisonRepository;
    @Autowired UserJokeRatingRepository ratingRepository;
    @Autowired JokeCandidateRepository candidateRepository;

    @BeforeEach
    void clearData() {
        ratingRepository.deleteAll();
        comparisonRepository.deleteAll();
        duelRepository.deleteAll();
        resultRepository.deleteAll();
        occurrenceRepository.deleteAll();
        trialRepository.deleteAll();
        candidateRepository.deleteAll();
    }

    // -------------------------------------------------------------------------
    // (a) Shared first candidate → IDENTICAL status, no duel, no Elo change

    @Test
    void identicalFirstCandidateProducesIdenticalStatusWithoutDuel() {
        // Candidate X is the same punchline — saveOrFind will return the same row for both.
        JokeCandidate candidateX = candidateWriteService.saveOrFind(
                OWNER, null, SETUP, "Hej to puenta X", GEN_ID, "mock-model");
        JokeCandidate candidateY = candidateWriteService.saveOrFind(
                OWNER, null, SETUP, "To puenta Y (inna)", GEN_ID + "-2", "mock-model");

        ConfigExperimentTrial trialA = experimentService.startTrial(
                OWNER, SETUP, ORIG_PUNCHLINE, "config-classic");
        ConfigExperimentTrial trialB = experimentService.startTrial(
                OWNER, SETUP, ORIG_PUNCHLINE, "config-wide");

        // Both configs produce X as first result (and B additionally produces Y).
        experimentService.recordOccurrences(trialA, GEN_ID, List.of(candidateX));
        experimentService.recordOccurrences(trialB, GEN_ID + "-b", List.of(candidateX, candidateY));

        Optional<CreateDuelResponse> duelResp = experimentService.compareTrials(
                trialA.getTrialId(), trialB.getTrialId(), OWNER,
                new Random(42L));

        assertThat(duelResp).as("IDENTICAL → no duel returned").isEmpty();

        List<ConfigExperimentResult> results = resultRepository.findByOwnerUserId(OWNER);
        assertThat(results).hasSize(1);
        assertThat(results.get(0).getStatus()).isEqualTo(ConfigExperimentResultStatus.IDENTICAL);

        assertThat(duelRepository.findAll()).as("no ArenaDuel must be created").isEmpty();
        assertThat(comparisonRepository.findAll()).as("no vote must be recorded").isEmpty();
        assertThat(ratingRepository.findAll()).as("Elo must not change").isEmpty();
    }

    // -------------------------------------------------------------------------
    // (b) Generation error → trial has ERROR status, no occurrence written

    @Test
    void trialErrorStatusIsSetWhenGenerationFails() {
        ConfigExperimentTrial trial = experimentService.startTrial(
                OWNER, SETUP, ORIG_PUNCHLINE, "config-classic");

        // Simulate timeout / no punchline returned.
        experimentService.markTrialError(trial);

        ConfigExperimentTrial reloaded = trialRepository.findByTrialId(trial.getTrialId())
                .orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(ConfigExperimentTrialStatus.ERROR);
        assertThat(occurrenceRepository.findByTrialIdOrderByPositionAsc(trial.getTrialId()))
                .as("no occurrence must exist for a failed trial").isEmpty();
    }

    // -------------------------------------------------------------------------
    // (c) Changed original punchline → different input hash → no comparison

    @Test
    void differentOriginalPunchlineHashPreventsComparison() {
        ConfigExperimentTrial trialV1 = experimentService.startTrial(
                OWNER, SETUP, "Puenta oryginalna v1", "config-a");
        ConfigExperimentTrial trialV2 = experimentService.startTrial(
                OWNER, SETUP, "Puenta oryginalna v2 — zmieniona", "config-a");

        // Both trials get a valid occurrence.
        JokeCandidate cA = candidateWriteService.saveOrFind(
                OWNER, null, SETUP, "Wynik dla v1", GEN_ID, "mock");
        JokeCandidate cB = candidateWriteService.saveOrFind(
                OWNER, null, SETUP, "Wynik dla v2", GEN_ID + "-2", "mock");
        experimentService.recordOccurrences(trialV1, GEN_ID, List.of(cA));
        experimentService.recordOccurrences(trialV2, GEN_ID + "-2", List.of(cB));

        Optional<CreateDuelResponse> duelResp = experimentService.compareTrials(
                trialV1.getTrialId(), trialV2.getTrialId(), OWNER,
                new Random(99L));

        assertThat(duelResp).as("mismatched input hash → no comparison").isEmpty();
        assertThat(resultRepository.findByOwnerUserId(OWNER))
                .as("no result record must be created when hashes differ").isEmpty();
    }

    // -------------------------------------------------------------------------
    // IT: occurrence insertion preserves [X, Y] order even when X is a deduplicated row

    @Test
    void occurrencesPreservePositionOrderWithDeduplicatedCandidates() {
        JokeCandidate candidateX = candidateWriteService.saveOrFind(
                OWNER, null, SETUP, "Puenta X (dedup)", GEN_ID, "mock");
        JokeCandidate candidateY = candidateWriteService.saveOrFind(
                OWNER, null, SETUP, "Puenta Y (inna)", GEN_ID + "-2", "mock");

        // Simulate configB also producing X first (via dedup).
        JokeCandidate duplicateX = candidateWriteService.saveOrFind(
                OWNER, null, SETUP, "Puenta X (dedup)", GEN_ID + "-dup", "mock");
        assertThat(duplicateX.getId())
                .as("saveOrFind must return the SAME row for the same punchline")
                .isEqualTo(candidateX.getId());

        ConfigExperimentTrial trial = experimentService.startTrial(
                OWNER, SETUP, ORIG_PUNCHLINE, "config-wide");
        // Record [X, Y] as results of this trial.
        experimentService.recordOccurrences(trial, GEN_ID, List.of(candidateX, candidateY));

        List<ConfigExperimentOccurrence> occurrences =
                occurrenceRepository.findByTrialIdOrderByPositionAsc(trial.getTrialId());

        assertThat(occurrences).hasSize(2);
        assertThat(occurrences.get(0).getCandidateId())
                .as("position 0 must be X").isEqualTo(candidateX.getId());
        assertThat(occurrences.get(0).getPosition()).isEqualTo(0);
        assertThat(occurrences.get(1).getCandidateId())
                .as("position 1 must be Y").isEqualTo(candidateY.getId());
        assertThat(occurrences.get(1).getPosition()).isEqualTo(1);

        assertThat(candidateRepository.findAll())
                .as("only one JokeCandidate row must exist for punchline X (dedup)")
                .extracting(JokeCandidate::getPunchline)
                .containsExactlyInAnyOrder("Puenta X (dedup)", "Puenta Y (inna)");
    }

    // -------------------------------------------------------------------------
    // IT: slot randomisation — Random.nextBoolean() result determines configAInDuelSlotA

    @Test
    void slotAssignmentReflectsRandomNextBoolean() {
        JokeCandidate cA = candidateWriteService.saveOrFind(
                OWNER, null, SETUP, "Puenta Alpha", GEN_ID, "mock");
        JokeCandidate cB = candidateWriteService.saveOrFind(
                OWNER, null, SETUP, "Puenta Beta", GEN_ID + "-2", "mock");

        // Case 1: Random returns true → configA should be in slot A.
        Random alwaysTrue = mock(Random.class);
        when(alwaysTrue.nextBoolean()).thenReturn(true);

        ConfigExperimentTrial trialA1 = experimentService.startTrial(
                OWNER, SETUP, ORIG_PUNCHLINE, "config-a");
        ConfigExperimentTrial trialB1 = experimentService.startTrial(
                OWNER, SETUP, ORIG_PUNCHLINE, "config-b");
        experimentService.recordOccurrences(trialA1, GEN_ID, List.of(cA));
        experimentService.recordOccurrences(trialB1, GEN_ID + "-b1", List.of(cB));

        Optional<CreateDuelResponse> resp1 = experimentService.compareTrials(
                trialA1.getTrialId(), trialB1.getTrialId(), OWNER, alwaysTrue);
        assertThat(resp1).isPresent();
        assertThat(resp1.get().candidateA().id())
                .as("true → config A's candidate in slot A").isEqualTo(cA.getId());
        ConfigExperimentResult result1 = resultRepository
                .findByTrialAIdAndTrialBId(trialA1.getTrialId(), trialB1.getTrialId())
                .orElseThrow();
        assertThat(result1.getConfigAInDuelSlotA()).isTrue();

        // Case 2: Random returns false → configA should be in slot B.
        resultRepository.deleteAll();
        duelRepository.deleteAll();

        Random alwaysFalse = mock(Random.class);
        when(alwaysFalse.nextBoolean()).thenReturn(false);

        ConfigExperimentTrial trialA2 = experimentService.startTrial(
                OWNER, SETUP, ORIG_PUNCHLINE, "config-a");
        ConfigExperimentTrial trialB2 = experimentService.startTrial(
                OWNER, SETUP, ORIG_PUNCHLINE, "config-b");
        experimentService.recordOccurrences(trialA2, GEN_ID + "-a2", List.of(cA));
        experimentService.recordOccurrences(trialB2, GEN_ID + "-b2", List.of(cB));

        Optional<CreateDuelResponse> resp2 = experimentService.compareTrials(
                trialA2.getTrialId(), trialB2.getTrialId(), OWNER, alwaysFalse);
        assertThat(resp2).isPresent();
        assertThat(resp2.get().candidateA().id())
                .as("false → config B's candidate in slot A").isEqualTo(cB.getId());
        ConfigExperimentResult result2 = resultRepository
                .findByTrialAIdAndTrialBId(trialA2.getTrialId(), trialB2.getTrialId())
                .orElseThrow();
        assertThat(result2.getConfigAInDuelSlotA()).isFalse();
    }

    // -------------------------------------------------------------------------
    // IT: different candidates → PENDING_VOTE duel created

    @Test
    void differentFirstCandidatesCreateDuelWithPendingVoteStatus() {
        JokeCandidate cA = candidateWriteService.saveOrFind(
                OWNER, null, SETUP, "Puenta Alpha", GEN_ID, "mock");
        JokeCandidate cB = candidateWriteService.saveOrFind(
                OWNER, null, SETUP, "Puenta Beta", GEN_ID + "-2", "mock");

        ConfigExperimentTrial trialA = experimentService.startTrial(
                OWNER, SETUP, ORIG_PUNCHLINE, "config-a");
        ConfigExperimentTrial trialB = experimentService.startTrial(
                OWNER, SETUP, ORIG_PUNCHLINE, "config-b");
        experimentService.recordOccurrences(trialA, GEN_ID, List.of(cA));
        experimentService.recordOccurrences(trialB, GEN_ID + "-b", List.of(cB));

        Optional<CreateDuelResponse> resp = experimentService.compareTrials(
                trialA.getTrialId(), trialB.getTrialId(), OWNER, new Random(42L));

        assertThat(resp).isPresent();
        CreateDuelResponse duel = resp.get();
        assertThat(duel.mode()).isEqualTo(ArenaMode.ARENA_PUNCHLINES);
        assertThat(List.of(duel.candidateA().id(), duel.candidateB().id()))
                .containsExactlyInAnyOrder(cA.getId(), cB.getId());

        List<ConfigExperimentResult> results = resultRepository.findByOwnerUserId(OWNER);
        assertThat(results).hasSize(1);
        assertThat(results.get(0).getStatus()).isEqualTo(ConfigExperimentResultStatus.PENDING_VOTE);
        assertThat(results.get(0).getDuelId()).isNotNull();
        assertThat(results.get(0).getConfigAInDuelSlotA()).isNotNull();

        assertThat(duelRepository.findAll()).as("one ArenaDuel must be created").hasSize(1);
    }

    // -------------------------------------------------------------------------
    // Helper: a fresh JokeCandidate with a given owner and setup_group_id

    private long saveCandidate(String owner, String setupGroupId, String setup, String punchline) {
        JokeCandidate c = new JokeCandidate(
                owner, null, setupGroupId, setup, punchline,
                "pl", CandidateOrigin.USER_CREATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null, null, Instant.now());
        return candidateRepository.saveAndFlush(c).getId();
    }
}
