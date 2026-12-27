package pl.bankzartow.arena;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;
import pl.bankzartow.joke.JokeService;

/**
 * Integration test for T-127: ELO replay gives bit-identical result before and after
 * joke deletion (anonymised candidates with comparison history act as tombstones).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = {"app.post.anthropic.enabled=false",
        "app.arena.retention-cron=-"})
class JokeDeletionArenaIT {

    private static final String OWNER = "arena-del-test@example.com";
    private static final String SCOPE = "pl-jokes-v1";

    @Autowired
    private JokeCandidateRepository candidateRepository;
    @Autowired
    private JokeComparisonRepository comparisonRepository;
    @Autowired
    private UserJokeRatingRepository ratingRepository;
    @Autowired
    private VoteTransactor voteTransactor;
    @Autowired
    private RatingReplayService replayService;
    @Autowired
    private JokeRepository jokeRepository;
    @Autowired
    private JokeService jokeService;

    @BeforeEach
    void clean() {
        ratingRepository.deleteAll();
        comparisonRepository.deleteAll();
        candidateRepository.deleteAll();
        jokeRepository.deleteAll();
    }

    @Test
    void replayGivesBitIdenticalEloAfterJokeDeletion() {
        Joke joke = jokeRepository.save(new Joke("Żart areny " + UUID.randomUUID(), Instant.now()));
        long jokeId = joke.getId();

        JokeCandidate a = candidateRepository.saveAndFlush(new JokeCandidate(
                OWNER, jokeId, "group-arena-del-a",
                "Setup A del", "Punchline A del",
                "pl", CandidateOrigin.AI_GENERATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null, null, Instant.now()));

        JokeCandidate b = candidateRepository.saveAndFlush(new JokeCandidate(
                OWNER, jokeId, "group-arena-del-b",
                "Setup B del", "Punchline B del",
                "pl", CandidateOrigin.AI_GENERATED,
                CandidateVisibility.PRIVATE, CandidateStatus.GENERATED,
                null, null, null, null, Instant.now()));

        vote(a, b, ComparisonResult.A_WINS);
        vote(b, a, ComparisonResult.EQUALLY_FUNNY);

        Map<Long, UserJokeRating> before = loadRatings();
        assertThat(before).as("ratings must exist before deletion").isNotEmpty();

        jokeService.delete(jokeId, joke.getVersion());

        // Both candidates had comparison history → anonymised, not deleted
        assertThat(candidateRepository.findById(a.getId()))
                .as("candidate with comparison history must survive as tombstone").isPresent();
        assertThat(candidateRepository.findById(b.getId())).isPresent();
        assertThat(candidateRepository.findById(a.getId()).orElseThrow().getStatus())
                .isEqualTo(CandidateStatus.ARCHIVED);

        replayService.replayRatingsForOwnerAndScope(OWNER, SCOPE);

        Map<Long, UserJokeRating> after = loadRatings();
        assertThat(after.keySet())
                .as("replay must produce ratings for the same candidates")
                .isEqualTo(before.keySet());

        for (Long id : before.keySet()) {
            assertThat(after.get(id).getElo())
                    .as("elo bit-identical after replay for candidate " + id)
                    .isEqualByComparingTo(before.get(id).getElo());
            assertThat(after.get(id).getWins())
                    .as("wins bit-identical for candidate " + id)
                    .isEqualTo(before.get(id).getWins());
            assertThat(after.get(id).getLosses())
                    .as("losses bit-identical for candidate " + id)
                    .isEqualTo(before.get(id).getLosses());
        }
    }

    private void vote(JokeCandidate a, JokeCandidate b, ComparisonResult result) {
        voteTransactor.applyVote(UUID.randomUUID(), OWNER, a, b,
                new VoteRequest(a.getId(), b.getId(), result, null),
                ArenaMode.ARENA_JOKES, Instant.now());
    }

    private Map<Long, UserJokeRating> loadRatings() {
        return ratingRepository.findByOwnerUserIdAndRankingScope(OWNER, SCOPE)
                .stream()
                .collect(Collectors.toMap(UserJokeRating::getCandidateId, Function.identity()));
    }
}
