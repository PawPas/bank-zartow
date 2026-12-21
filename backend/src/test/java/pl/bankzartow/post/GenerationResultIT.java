package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.arena.CandidateWriteService;
import pl.bankzartow.arena.JokeCandidateRepository;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;
import pl.bankzartow.post.SseTestClient.SseEvent;
import pl.bankzartow.post.SseTestClient.SseStream;

import java.time.Duration;

/**
 * Integration tests for T-094: generation_result table, SSE event format, and DB replay.
 *
 * <p>Mock generator (3 proposals, no Critic) is used. Scores 8.5 and 6.0 are injected
 * directly via {@link GenerationResultService} to test candidate deduplication and score
 * storage without requiring a live Critic call.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class GenerationResultIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private JokeCandidateRepository candidateRepository;

    @Autowired
    private GenerationResultRepository resultRepository;

    @Autowired
    private CandidateWriteService candidateWriteService;

    @Autowired
    private GenerationResultService generationResultService;

    @Autowired
    private LoginTokenService tokenService;

    @Autowired
    private GenerationJobStore jobStore;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        AuthTestFixtures.registerMagicLinkProperties(registry);
        registry.add("app.magic-link.rate.confirm-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
        registry.add("app.post.alternate-endings.mock-count", () -> "2");
        registry.add("app.post.alternate-endings.mock-interval", () -> "0ms");
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @BeforeEach
    void clearData() {
        resultRepository.deleteAll();
        candidateRepository.deleteAll();
        jokeRepository.deleteAll();
    }

    // -------------------------------------------------------------------------
    // Helper methods
    // -------------------------------------------------------------------------

    private SseTestClient authenticatedClient() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        return client;
    }

    private List<SseEvent> drainProposals(SseTestClient client, long jokeId) throws Exception {
        String generationId = client.startGeneration(jokeId);
        List<SseEvent> proposals = new ArrayList<>();
        try (SseStream stream = client.openStream(jokeId, generationId)) {
            SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(5))) != null) {
                if ("proposal".equals(event.name())) {
                    proposals.add(event);
                }
            }
        }
        return proposals;
    }

    // -------------------------------------------------------------------------
    // Tests
    // -------------------------------------------------------------------------

    /**
     * Same intro + text in two different jokes → same candidateId (deduplication preserved),
     * but two separate generation_result rows — each with its own ai_composite_score.
     */
    @Test
    void sameTextInTwoJokes_oneCandidateTwoResults() {
        Joke joke1 = jokeRepository.save(new Joke("Wspólny żart", Instant.now()));
        Joke joke2 = jokeRepository.save(new Joke("Wspólny żart", Instant.now()));
        String owner = AuthTestFixtures.EMAIL;
        String intro = "Intro testu";
        String punchline = "Ta sama puenta";
        String gen1 = UUID.randomUUID().toString();
        String gen2 = UUID.randomUUID().toString();

        var c1 = candidateWriteService.saveOrFind(owner, joke1.getId(), intro, punchline,
                gen1, "mock", "v1");
        var c2 = candidateWriteService.saveOrFind(owner, joke2.getId(), intro, punchline,
                gen2, "mock", "v1");

        // Same text + intro → same candidateId
        assertThat(c1.getId()).isEqualTo(c2.getId());
        long sharedCandidateId = c1.getId();

        // Save two separate generation_results with different scores
        GenerationResult r1 = generationResultService.save(
                gen1, 0, sharedCandidateId, owner, "classic", null, null, 8.5, null, null);
        GenerationResult r2 = generationResultService.save(
                gen2, 0, sharedCandidateId, owner, "classic", null, null, 6.0, null, null);

        assertThat(r1.getId()).isNotEqualTo(r2.getId());
        assertThat(r1.getAiCompositeScore()).isEqualTo(8.5);
        assertThat(r2.getAiCompositeScore()).isEqualTo(6.0);
        assertThat(r1.getCandidateId()).isEqualTo(sharedCandidateId);
        assertThat(r2.getCandidateId()).isEqualTo(sharedCandidateId);

        // Both results accessible via generationId
        assertThat(generationResultService.findByGenerationId(gen1)).hasSize(1);
        assertThat(generationResultService.findByGenerationId(gen2)).hasSize(1);
        assertThat(generationResultService.findById(r1.getId())).isPresent();
    }

    /**
     * SSE proposal event carries a non-null resultId and does NOT expose ai_composite_score.
     */
    @Test
    void sseProposalHasResultIdAndNoAiScore() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Żart SSE wynik", Instant.now()));

        List<SseEvent> proposals = drainProposals(client, joke.getId());
        assertThat(proposals).isNotEmpty();

        for (SseEvent event : proposals) {
            String data = event.data();
            // resultId must be present and non-null (new generation → mock produces candidates)
            Object resultId = JsonPath.read(data, "$.resultId");
            assertThat(resultId).as("resultId should be non-null in SSE event").isNotNull();
            assertThat(resultId.toString()).isNotBlank();

            // ai_composite_score must not appear in SSE event JSON (hidden before rating)
            assertThat(data).as("SSE proposal must not contain aiCompositeScore")
                    .doesNotContain("aiCompositeScore")
                    .doesNotContain("aiScore")
                    .doesNotContain("ai_composite_score");
        }
    }

    /**
     * Mock generator produces null compositeScore → ai_composite_score stored as NULL in DB.
     */
    @Test
    void saveWithoutSseSubscriber_nullScoreStoredCorrectly() {
        Joke joke = jokeRepository.save(new Joke("Żart bezpośredni", Instant.now()));
        String owner = AuthTestFixtures.EMAIL;
        String gen = UUID.randomUUID().toString();

        var candidate = candidateWriteService.saveOrFind(owner, joke.getId(),
                "Intro", "Puenta z null", gen, "mock", "v1");

        GenerationResult result = generationResultService.save(
                gen, 0, candidate.getId(), owner, "classic", null, null, null, null, null);

        assertThat(result.getAiCompositeScore()).isNull();
        assertThat(generationResultService.findById(result.getId())).isPresent();
    }

    /**
     * Reconnect from DB (after in-memory sink is evicted) includes resultId for each
     * proposal — same resultIds as the original live stream.
     */
    @Test
    void reconstructFromDb_includesResultId() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Żart odtworzenie", Instant.now()));

        // Run the generation and collect resultIds from live stream
        String generationId = client.startGeneration(joke.getId());
        List<String> liveResultIds = new ArrayList<>();
        try (SseStream stream = client.openStream(joke.getId(), generationId)) {
            SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(5))) != null) {
                if ("proposal".equals(event.name())) {
                    Object rid = JsonPath.read(event.data(), "$.resultId");
                    if (rid != null) {
                        liveResultIds.add(rid.toString());
                    }
                }
            }
        }
        assertThat(liveResultIds).isNotEmpty();

        // Evict the in-memory sink to force reconstructFromDb on the next connect
        jobStore.evictSink(generationId);

        // Reconnect: should now use reconstructFromDb
        List<String> replayResultIds = new ArrayList<>();
        try (SseStream stream = client.openStream(joke.getId(), generationId)) {
            SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(5))) != null) {
                if ("proposal".equals(event.name())) {
                    Object rid = JsonPath.read(event.data(), "$.resultId");
                    if (rid != null) {
                        replayResultIds.add(rid.toString());
                    }
                }
            }
        }

        assertThat(replayResultIds).containsExactlyInAnyOrderElementsOf(liveResultIds);
    }

    /**
     * findAllById returns a map keyed by UUID for the requested IDs.
     */
    @Test
    void findAllById_returnsRequestedResults() {
        Joke joke = jokeRepository.save(new Joke("Żart batch", Instant.now()));
        String owner = AuthTestFixtures.EMAIL;
        String gen = UUID.randomUUID().toString();

        var c = candidateWriteService.saveOrFind(owner, joke.getId(), "i", "p", gen, "m", "v");
        GenerationResult r1 = generationResultService.save(gen, 0, c.getId(), owner, "classic", null, null, 7.0, null, null);
        GenerationResult r2 = generationResultService.save(gen + "x", 0, c.getId(), owner, "classic", null, null, 5.0, null, null);

        Map<UUID, GenerationResult> map = generationResultService.findAllById(
                List.of(r1.getId(), r2.getId()));
        assertThat(map).containsKey(r1.getId());
        assertThat(map).containsKey(r2.getId());
    }
}
