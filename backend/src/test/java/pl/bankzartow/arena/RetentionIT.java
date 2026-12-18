package pl.bankzartow.arena;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import pl.bankzartow.TestcontainersConfiguration;

/**
 * Integration tests for RetentionService (task T-049).
 *
 * Uses real clock + candidates created with createdAt 10 days in the past to simulate
 * the retention threshold being crossed. Candidates created at Instant.now() are "recent"
 * and must not be touched.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = {"app.post.anthropic.enabled=false", "app.arena.retention-cron=-"})
class RetentionIT {

    private static final String OWNER = "retention-test@example.com";
    private static final String SCOPE = "pl-jokes-v1";

    @Autowired
    private JokeCandidateRepository candidateRepository;
    @Autowired
    private JokeComparisonRepository comparisonRepository;
    @Autowired
    private UserJokeRatingRepository ratingRepository;
    @Autowired
    private RetentionService retentionService;
    @Autowired
    private RetentionJob retentionJob;
    @Autowired
    private DuelPairingService pairingService;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private CandidateWriteService candidateWriteService;
    @Autowired
    private VoteTransactor voteTransactor;
    @Autowired
    private RatingReplayService replayService;

    @BeforeEach
    void clearData() {
        ratingRepository.deleteAll();
        comparisonRepository.deleteAll();
        candidateRepository.deleteAll();
    }

    // -------------------------------------------------------------------------
    // Category 1: PROMOTED — never touched

    @Test
    void promotedCandidateOlderThan7DaysWithoutHistoryIsNotTouched() {
        JokeCandidate c = candidateRepository.saveAndFlush(
                candidate(CandidateStatus.PROMOTED, old()));

        retentionService.applyRetention();

        assertThat(candidateRepository.findById(c.getId()))
                .as("PROMOTED candidate must never be deleted")
                .isPresent();
        JokeCandidate loaded = candidateRepository.findById(c.getId()).orElseThrow();
        assertThat(loaded.getStatus()).isEqualTo(CandidateStatus.PROMOTED);
        assertThat(loaded.getSetup()).isEqualTo("Setup retencji");
    }

    @Test
    void promotedCandidateOlderThan7DaysWithHistoryIsNotTouched() {
        JokeCandidate c = candidateRepository.saveAndFlush(
                candidate(CandidateStatus.PROMOTED, old()));
        JokeCandidate b = candidateRepository.saveAndFlush(
                candidate(CandidateStatus.PROMOTED, old()));
        vote(c, b, ComparisonResult.A_WINS);

        retentionService.applyRetention();

        JokeCandidate loadedC = candidateRepository.findById(c.getId()).orElseThrow();
        assertThat(loadedC.getSetup()).isEqualTo("Setup retencji");
        assertThat(loadedC.getStatus()).isEqualTo(CandidateStatus.PROMOTED);
        assertThat(candidateRepository.findById(b.getId())).isPresent();
    }

    // -------------------------------------------------------------------------
    // Category 2: non-PROMOTED, old, no comparison history → deleted

    @Test
    void nonPromotedWithoutHistoryOlderThan7DaysIsDeleted() {
        JokeCandidate c = candidateRepository.saveAndFlush(
                candidate(CandidateStatus.GENERATED, old()));

        retentionService.applyRetention();

        assertThat(candidateRepository.findById(c.getId()))
                .as("non-PROMOTED candidate without history must be deleted after retention period")
                .isEmpty();
    }

    // -------------------------------------------------------------------------
    // Category 3: non-PROMOTED, old, with comparison history → anonymized, rating intact

    @Test
    void nonPromotedWithHistoryOlderThan7DaysIsAnonymizedAndRatingIntact() {
        JokeCandidate c = candidateRepository.saveAndFlush(
                candidate(CandidateStatus.GENERATED, old()));
        JokeCandidate b = candidateRepository.saveAndFlush(
                candidate(CandidateStatus.GENERATED, old()));
        vote(c, b, ComparisonResult.A_WINS);

        UserJokeRating ratingBefore = ratingRepository
                .findByOwnerUserIdAndRankingScopeAndCandidateId(OWNER, SCOPE, c.getId())
                .orElseThrow();

        retentionService.applyRetention();

        JokeCandidate anonymized = candidateRepository.findById(c.getId()).orElseThrow();
        assertThat(anonymized.getSetup())
                .as("setup must be replaced with placeholder after retention anonymization")
                .isEqualTo(RetentionService.ANONYMIZED_PLACEHOLDER);
        assertThat(anonymized.getPunchline())
                .as("punchline must be replaced with placeholder after retention anonymization")
                .isEqualTo(RetentionService.ANONYMIZED_PLACEHOLDER);
        assertThat(anonymized.getStatus())
                .as("anonymized candidate status must be ARCHIVED")
                .isEqualTo(CandidateStatus.ARCHIVED);

        UserJokeRating ratingAfter = ratingRepository
                .findByOwnerUserIdAndRankingScopeAndCandidateId(OWNER, SCOPE, c.getId())
                .orElseThrow();
        assertThat(ratingAfter.getElo())
                .as("elo must be unchanged after anonymization")
                .isEqualByComparingTo(ratingBefore.getElo());
        assertThat(ratingAfter.getWins())
                .as("wins must be unchanged after anonymization")
                .isEqualTo(ratingBefore.getWins());
        assertThat(ratingAfter.getLosses())
                .as("losses must be unchanged after anonymization")
                .isEqualTo(ratingBefore.getLosses());
        assertThat(ratingAfter.getComparisonCount())
                .as("comparisonCount must be unchanged after anonymization")
                .isEqualTo(ratingBefore.getComparisonCount());
    }

    @Test
    void jobScrubsRealWriterKeysAndHistoricalVoteWithoutChangingReplayOrReusingTombstone() {
        String setup = "  WSTĘP     tylko do testu ";
        String punchline = "  Sekretna    PUENTA ";
        JokeCandidate a = candidateWriteService.saveOrFind(OWNER, null, setup, punchline, "gen-1", "model");
        JokeCandidate b = candidateWriteService.saveOrFind(OWNER, null, "Inny wstęp", "Inna puenta", "gen-1", "model");
        vote(a, b, ComparisonResult.A_WINS);
        JokeComparison event = comparisonRepository.findByOwnerUserIdAndRankingScopeOrderBySequenceAsc(OWNER, SCOPE)
                .getFirst();
        assertThat(event.getSetupGroupId()).isNull();
        assertThat(a.getContentHash()).contains("wstęp tylko do testu", "sekretna puenta");
        assertThat(a.getSetupGroupId()).contains("wstęp tylko do testu");
        // Simulate an existing vote written before ARENA_JOKES stopped copying this key.
        jdbc.update("update joke_comparison set setup_group_id = ? where candidate_a_id = ?",
                a.getSetupGroupId(), a.getId());
        jdbc.update("update joke_candidate set created_at = ? where id = ?",
                java.sql.Timestamp.from(old()), a.getId());
        Map<Long, UserJokeRating> before = loadRatings();

        retentionJob.run();
        retentionJob.run();

        JokeCandidate archived = candidateRepository.findById(a.getId()).orElseThrow();
        assertThat(archived.getSetup()).isEqualTo(RetentionService.ANONYMIZED_PLACEHOLDER);
        assertThat(archived.getPunchline()).isEqualTo(RetentionService.ANONYMIZED_PLACEHOLDER);
        assertThat(archived.getContentHash()).isNull();
        assertThat(archived.getSetupGroupId()).isEqualTo(RetentionService.ARCHIVED_SETUP_GROUP);
        assertThat(archived.getStatus()).isEqualTo(CandidateStatus.ARCHIVED);
        JokeComparison redacted = comparisonRepository.findByDuelId(event.getDuelId()).orElseThrow();
        assertThat(redacted.getSetupGroupId()).isNull();
        assertThat(redacted.getResult()).isEqualTo(event.getResult());
        assertThat(redacted.getSequence()).isEqualTo(event.getSequence());

        replayService.replayRatingsForOwnerAndScope(OWNER, SCOPE);
        assertThat(loadRatings()).hasSameSizeAs(before);
        loadRatings().forEach((id, rating) -> assertThat(rating.getElo())
                .isEqualByComparingTo(before.get(id).getElo()));

        assertThatThrownBy(() -> vote(a, b, ComparisonResult.A_WINS))
                .isInstanceOf(CandidateNotFoundException.class);
        assertThatThrownBy(() -> pairingService.selectPair(ArenaMode.ARENA_JOKES, OWNER))
                .isInstanceOf(NoPairsAvailableException.class);
        JokeCandidate regenerated = candidateWriteService.saveOrFind(OWNER, null, setup, punchline, "gen-2", "model");
        assertThat(regenerated.getId()).isNotEqualTo(a.getId());
        assertThat(regenerated.getPunchline()).isEqualTo(punchline);
        assertThat(candidateWriteService.saveOrFindForBankEntry(OWNER, null, setup, punchline).getId())
                .isEqualTo(regenerated.getId());
        assertThat(candidateRepository.findById(a.getId()).orElseThrow().getStatus())
                .isEqualTo(CandidateStatus.ARCHIVED);
    }

    @Test
    void jobRepairsLegacyArchivedRowsWithTextBearingKeys() {
        JokeCandidate a = candidateWriteService.saveOrFind(OWNER, null, "Stary wstęp", "Stara puenta", "gen", "model");
        JokeCandidate b = candidateWriteService.saveOrFind(OWNER, null, "Nowy wstęp", "Nowa puenta", "gen", "model");
        vote(a, b, ComparisonResult.B_WINS);
        jdbc.update("update joke_candidate set status = 'ARCHIVED', created_at = ?, setup = ?, punchline = ? where id = ?",
                java.sql.Timestamp.from(old()), RetentionService.ANONYMIZED_PLACEHOLDER,
                RetentionService.ANONYMIZED_PLACEHOLDER, a.getId());
        jdbc.update("update joke_comparison set setup_group_id = ? where candidate_a_id = ?",
                a.getSetupGroupId(), a.getId());

        retentionJob.run();

        JokeCandidate archived = candidateRepository.findById(a.getId()).orElseThrow();
        assertThat(archived.getContentHash()).isNull();
        assertThat(archived.getSetupGroupId()).isEqualTo(RetentionService.ARCHIVED_SETUP_GROUP);
        assertThat(comparisonRepository.findByOwnerUserIdAndRankingScopeOrderBySequenceAsc(OWNER, SCOPE))
                .singleElement().satisfies(comparison -> assertThat(comparison.getSetupGroupId()).isNull());
    }

    // -------------------------------------------------------------------------
    // No retention for recent candidates

    @Test
    void candidateYoungerThan7DaysIsNotTouched() {
        JokeCandidate c = candidateRepository.saveAndFlush(
                candidate(CandidateStatus.GENERATED, Instant.now()));

        retentionService.applyRetention();

        JokeCandidate loaded = candidateRepository.findById(c.getId()).orElseThrow();
        assertThat(loaded.getStatus())
                .as("recent candidate must not have its status changed by retention")
                .isEqualTo(CandidateStatus.GENERATED);
        assertThat(loaded.getSetup())
                .as("recent candidate content must remain unchanged")
                .isEqualTo("Setup retencji");
    }

    // -------------------------------------------------------------------------
    // Replay after anonymization still gives consistent ratings

    @Test
    void replayAfterAnonymizationGivesConsistentResult() {
        JokeCandidate c = candidateRepository.saveAndFlush(
                candidate(CandidateStatus.GENERATED, old()));
        JokeCandidate b = candidateRepository.saveAndFlush(
                candidate(CandidateStatus.GENERATED, old()));
        vote(c, b, ComparisonResult.A_WINS);
        vote(b, c, ComparisonResult.B_WINS);

        Map<Long, UserJokeRating> before = loadRatings();

        retentionService.applyRetention();
        replayService.replayRatingsForOwnerAndScope(OWNER, SCOPE);

        Map<Long, UserJokeRating> after = loadRatings();
        assertThat(after.keySet())
                .as("replay after anonymization must produce ratings for the same candidates")
                .isEqualTo(before.keySet());
        for (Long id : before.keySet()) {
            assertThat(after.get(id).getElo())
                    .as("elo bit-identical after replay for candidate " + id)
                    .isEqualByComparingTo(before.get(id).getElo());
            assertThat(after.get(id).getWins())
                    .as("wins bit-identical after replay for candidate " + id)
                    .isEqualTo(before.get(id).getWins());
            assertThat(after.get(id).getLosses())
                    .as("losses bit-identical after replay for candidate " + id)
                    .isEqualTo(before.get(id).getLosses());
        }
    }

    // -------------------------------------------------------------------------
    // saveOrFindForBankEntry sets PROMOTED

    @Test
    void saveOrFindForBankEntrySetsPromotedOnExistingAiGeneratedCandidate() {
        String setup = "AI Setup do banku";
        String punchline = "AI Punchline do banku";
        String hash = CandidateWriteService.computeContentHash(setup, punchline);

        JokeCandidate aiCandidate = candidateRepository.saveAndFlush(new JokeCandidate(
                OWNER, null, "group-promo",
                setup, punchline,
                "pl", CandidateOrigin.AI_GENERATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                "gen-1", "model-x", null,
                hash, old()));

        JokeCandidate result = candidateWriteService.saveOrFindForBankEntry(
                OWNER, null, setup, punchline);

        assertThat(result.getId())
                .as("saveOrFindForBankEntry must reuse the existing AI_GENERATED candidate")
                .isEqualTo(aiCandidate.getId());
        assertThat(result.getStatus())
                .as("existing AI_GENERATED candidate must be PROMOTED after bank save")
                .isEqualTo(CandidateStatus.PROMOTED);
        assertThat(candidateRepository.findById(aiCandidate.getId()).orElseThrow().getStatus())
                .as("PROMOTED status must be persisted in DB")
                .isEqualTo(CandidateStatus.PROMOTED);
    }

    @Test
    void saveOrFindForBankEntrySetsPromotedOnNewUserCreatedCandidate() {
        JokeCandidate result = candidateWriteService.saveOrFindForBankEntry(
                OWNER, null, "Reczny Setup", "Reczna Punchline");

        assertThat(result.getStatus())
                .as("newly created USER_CREATED candidate from bank save must be PROMOTED")
                .isEqualTo(CandidateStatus.PROMOTED);
        assertThat(result.getOrigin())
                .as("manually entered candidate origin must be USER_CREATED")
                .isEqualTo(CandidateOrigin.USER_CREATED);
        assertThat(candidateRepository.findById(result.getId()).orElseThrow().getStatus())
                .as("PROMOTED status must be persisted in DB")
                .isEqualTo(CandidateStatus.PROMOTED);
    }

    // -------------------------------------------------------------------------
    // helpers

    private static Instant old() {
        return Instant.now().minus(10, ChronoUnit.DAYS);
    }

    private int candidateSeq = 0;

    private JokeCandidate candidate(CandidateStatus status, Instant createdAt) {
        return new JokeCandidate(
                OWNER, null, "group-ret-" + candidateSeq++,
                "Setup retencji", "Punchline retencji",
                "pl", CandidateOrigin.USER_CREATED,
                CandidateVisibility.PRIVATE, status,
                null, null, null, null, createdAt);
    }

    private void vote(JokeCandidate a, JokeCandidate b, ComparisonResult result) {
        voteTransactor.applyVote(UUID.randomUUID(), OWNER, a, b,
                new VoteRequest(a.getId(), b.getId(), result, null), ArenaMode.ARENA_JOKES, Instant.now());
    }

    private Map<Long, UserJokeRating> loadRatings() {
        return ratingRepository.findByOwnerUserIdAndRankingScope(OWNER, SCOPE)
                .stream()
                .collect(Collectors.toMap(UserJokeRating::getCandidateId, Function.identity()));
    }
}
