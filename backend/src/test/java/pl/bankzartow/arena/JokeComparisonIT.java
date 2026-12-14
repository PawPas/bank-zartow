package pl.bankzartow.arena;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.TestPropertySource;
import pl.bankzartow.TestcontainersConfiguration;

/**
 * Integration tests for JokeComparison and UserJokeRating persistence (task T-040).
 * Verifies that uniqueness constraints required by the task acceptance criteria are
 * enforced at the database level, not just in application code.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "app.post.anthropic.enabled=false")
class JokeComparisonIT {

    private static final Instant NOW = Instant.parse("2026-12-13T12:00:00Z");
    private static final String OWNER = "arena-test@example.com";
    private static final String SCOPE = "pl-jokes-v1";

    @Autowired
    private JokeComparisonRepository comparisonRepository;

    @Autowired
    private UserJokeRatingRepository ratingRepository;

    @BeforeEach
    void clearData() {
        comparisonRepository.deleteAll();
        ratingRepository.deleteAll();
    }

    @Test
    void savesAndReadsComparison() {
        UUID duelId = UUID.randomUUID();
        JokeComparison comparison = comparison(duelId, 1L, 2L, ComparisonResult.A_WINS);

        comparisonRepository.saveAndFlush(comparison);

        JokeComparison loaded = comparisonRepository.findByDuelId(duelId).orElseThrow();
        assertThat(loaded.getId()).isNotNull();
        assertThat(loaded.getDuelId()).isEqualTo(duelId);
        assertThat(loaded.getOwnerUserId()).isEqualTo(OWNER);
        assertThat(loaded.getCandidateAId()).isEqualTo(1L);
        assertThat(loaded.getCandidateBId()).isEqualTo(2L);
        assertThat(loaded.getResult()).isEqualTo(ComparisonResult.A_WINS);
        assertThat(loaded.getArenaMode()).isEqualTo(ArenaMode.ARENA_JOKES);
        assertThat(loaded.getRatingAlgorithmVersion()).isEqualTo("elo-v1");
    }

    @Test
    void duplicateDuelIdThrowsDataIntegrityViolation() {
        UUID duelId = UUID.randomUUID();
        comparisonRepository.saveAndFlush(comparison(duelId, 1L, 2L, ComparisonResult.A_WINS));

        assertThatThrownBy(() ->
                comparisonRepository.saveAndFlush(comparison(duelId, 3L, 4L, ComparisonResult.B_WINS)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void savesAndReadsRating() {
        UserJokeRating rating = new UserJokeRating(OWNER, SCOPE, 42L,
                BigDecimal.valueOf(1500), NOW, "elo-v1");

        ratingRepository.saveAndFlush(rating);

        UserJokeRating loaded = ratingRepository
                .findByOwnerUserIdAndRankingScopeAndCandidateId(OWNER, SCOPE, 42L)
                .orElseThrow();
        assertThat(loaded.getId()).isNotNull();
        assertThat(loaded.getElo()).isEqualByComparingTo(BigDecimal.valueOf(1500));
        assertThat(loaded.getWins()).isZero();
        assertThat(loaded.getLosses()).isZero();
        assertThat(loaded.getDraws()).isZero();
        assertThat(loaded.getComparisonCount()).isZero();
        assertThat(loaded.getNegativeCount()).isZero();
    }

    @Test
    void duplicateRatingKeyThrowsDataIntegrityViolation() {
        ratingRepository.saveAndFlush(new UserJokeRating(
                OWNER, SCOPE, 99L, BigDecimal.valueOf(1500), NOW, "elo-v1"));

        assertThatThrownBy(() -> ratingRepository.saveAndFlush(new UserJokeRating(
                OWNER, SCOPE, 99L, BigDecimal.valueOf(1600), NOW, "elo-v1")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // -------------------------------------------------------------------------

    private JokeComparison comparison(UUID duelId, long aId, long bId, ComparisonResult result) {
        return new JokeComparison(
                duelId, OWNER, aId, bId,
                ArenaMode.ARENA_JOKES, SCOPE, "pl",
                null, result, null, NOW, "elo-v1");
    }
}
