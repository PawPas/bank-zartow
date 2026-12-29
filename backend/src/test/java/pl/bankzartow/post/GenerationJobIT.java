package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.arena.JokeCandidateRepository;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;
import pl.bankzartow.joke.JokeService;
import pl.bankzartow.post.SseTestClient.SseEvent;
import pl.bankzartow.post.SseTestClient.SseStream;
import reactor.core.publisher.Flux;

/**
 * Integration tests for T-068: background generation, reconnect, deduplication, restart
 * recovery, and input-version isolation.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class,
        GenerationJobIT.MockConfig.class})
class GenerationJobIT {

    static volatile CountDownLatch slowFirstEmitted = new CountDownLatch(1);
    static volatile CountDownLatch slowAllDone = new CountDownLatch(1);

    @TestConfiguration
    static class MockConfig {
        @Primary
        @Bean
        AlternateEndingsGenerator slowThreeProposalGenerator() {
            // 3 proposals at 150 ms each so we can disconnect between them
            return request -> Flux.range(1, 3)
                    .map(i -> (GenerationEvent) new GenerationEvent.EndingProposed(
                            new AlternateEnding("Wariant " + i + " dla: " + request.originalEnding())))
                    .delayElements(Duration.ofMillis(150))
                    .doOnNext(ignored -> slowFirstEmitted.countDown())
                    .doOnComplete(() -> slowAllDone.countDown());
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private JokeService jokeService;

    @Autowired
    private JokeCandidateRepository candidateRepository;

    @Autowired
    private GenerationJobRepository generationJobRepository;

    @Autowired
    private GenerationJobService generationJobService;

    @Autowired
    private InterruptedJobsStartupRunner startupRunner;

    @Autowired
    private LoginTokenService tokenService;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        AuthTestFixtures.registerMagicLinkProperties(registry);
        registry.add("app.magic-link.rate.confirm-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
        registry.add("app.post.anthropic.enabled", () -> "false");
        registry.add("app.post.alternate-endings.mock-interval", () -> "0ms");
    }

    @BeforeEach
    void clean() {
        candidateRepository.deleteAll();
        generationJobRepository.deleteAll();
        jokeRepository.deleteAll();
        // Reset latches for each test
        slowFirstEmitted = new CountDownLatch(1);
        slowAllDone = new CountDownLatch(1);
    }

    private SseTestClient authenticatedClient() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        return client;
    }

    // -------------------------------------------------------------------------
    // 1. Disconnect and reconnect via generationId
    // -------------------------------------------------------------------------

    @Test
    void reconnectReturnsAllProposalsAfterGeneration() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Żart do powrotu", Instant.now()));

        String generationId = client.startGeneration(joke.getId());

        // Connect and disconnect early
        SseStream stream1 = client.openStream(joke.getId(), generationId);
        boolean gotFirst = slowFirstEmitted.await(5, TimeUnit.SECONDS);
        assertThat(gotFirst).isTrue();
        stream1.poll(Duration.ofSeconds(1));
        stream1.close();

        // Wait for generation to complete
        boolean done = slowAllDone.await(5, TimeUnit.SECONDS);
        assertThat(done).isTrue();

        // Reconnect and collect all events
        List<SseEvent> events = new ArrayList<>();
        try (SseStream stream2 = client.openStream(joke.getId(), generationId)) {
            assertThat(stream2.statusCode).isEqualTo(200);
            SseEvent e;
            while ((e = stream2.poll(Duration.ofSeconds(5))) != null) {
                events.add(e);
            }
        }

        long proposals = events.stream().filter(e -> "proposal".equals(e.name())).count();
        assertThat(proposals)
                .as("reconnect must deliver all 3 proposals")
                .isEqualTo(3);
    }

    // -------------------------------------------------------------------------
    // 2. Sequential start requests → same generationId (idempotency)
    // -------------------------------------------------------------------------

    @Test
    void twoStartRequestsForSameVersionReturnSameGenerationId() throws Exception {
        SseTestClient client1 = authenticatedClient();
        SseTestClient client2 = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Żart równoległy", Instant.now()));

        String gid1 = client1.startGeneration(joke.getId());
        String gid2 = client2.startGeneration(joke.getId());

        assertThat(gid2)
                .as("second start for same joke version must return existing generationId")
                .isEqualTo(gid1);

        // Drain both clients cleanly
        try (SseStream s = client1.openStream(joke.getId(), gid1)) {
            while (s.poll(Duration.ofSeconds(5)) != null) { /* drain */ }
        }
    }

    // -------------------------------------------------------------------------
    // 3. Concurrent starts race the unique partial index
    // -------------------------------------------------------------------------

    @Test
    void concurrentStartForSameVersionReturnsSameGenerationId() throws Exception {
        Joke joke = jokeRepository.save(new Joke("Żart wyścigu", Instant.now()));
        SseTestClient client1 = authenticatedClient();
        SseTestClient client2 = authenticatedClient();

        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService exec = Executors.newFixedThreadPool(2);

        Future<String> fut1 = exec.submit(() -> {
            barrier.await();
            return client1.startGeneration(joke.getId());
        });
        Future<String> fut2 = exec.submit(() -> {
            barrier.await();
            return client2.startGeneration(joke.getId());
        });

        exec.shutdown();
        String gid1 = fut1.get(10, TimeUnit.SECONDS);
        String gid2 = fut2.get(10, TimeUnit.SECONDS);

        assertThat(gid1)
                .as("both concurrent starts must return the same generationId — unique partial index deduplication")
                .isEqualTo(gid2);

        // Wait for the single generation to finish
        boolean done = slowAllDone.await(10, TimeUnit.SECONDS);
        assertThat(done).isTrue();

        // Only 1 generation ran: exactly 3 candidates for this generationId
        var candidates = candidateRepository.findByGenerationIdOrderById(gid1);
        assertThat(candidates)
                .as("unique partial index must ensure only one generation ran — exactly 3 candidates expected")
                .hasSize(3);

        try (SseStream s = client1.openStream(joke.getId(), gid1)) {
            while (s.poll(Duration.ofSeconds(2)) != null) { /* drain */ }
        }
    }

    // -------------------------------------------------------------------------
    // 4. Startup runner marks RUNNING jobs as FAILED
    // -------------------------------------------------------------------------

    @Test
    void startupRunnerMarksRunningJobsAsFailed() throws Exception {
        // Insert a RUNNING job directly
        String testGenerationId = "test-interrupted-" + Instant.now().toEpochMilli();
        Joke joke = jokeRepository.save(new Joke("Żart restartu", Instant.now()));
        generationJobService.startOrFindRunning(
                testGenerationId, joke.getId(), "test@example.com",
                "hash-restart-test", Instant.now().minusSeconds(60), null);

        GenerationJob before = generationJobRepository.findById(testGenerationId).orElseThrow();
        assertThat(before.getStatus()).isEqualTo(GenerationJobStatus.RUNNING);

        // Run the startup runner as if the app restarted
        startupRunner.run(null);

        GenerationJob after = generationJobRepository.findById(testGenerationId).orElseThrow();
        assertThat(after.getStatus())
                .as("startup runner must mark RUNNING jobs as FAILED")
                .isEqualTo(GenerationJobStatus.FAILED);
        assertThat(after.getErrorType())
                .as("error type must indicate restart interruption")
                .isEqualTo(InterruptedJobsStartupRunner.ERROR_TYPE);
        assertThat(after.getFinishedAt()).isNotNull();
    }

    // -------------------------------------------------------------------------
    // 5. Edit A→B: different hash → different job, isolated candidates
    // -------------------------------------------------------------------------

    @Test
    void differentContentVersionCreatesNewJob() throws Exception {
        SseTestClient client = authenticatedClient();

        // Create joke with a split so originalEnding contains version-specific text
        Joke blank = jokeRepository.save(new Joke("placeholder", Instant.now()));
        Joke jokeA = jokeService.updateEditorFields(blank.getId(), "Setup: ", "Wersja A puenta", blank.getVersion());

        // Start generation for version A
        String gidA = client.startGeneration(jokeA.getId());

        // Drain version A completely
        boolean doneA = slowAllDone.await(5, TimeUnit.SECONDS);
        assertThat(doneA).isTrue();
        try (SseStream s = client.openStream(jokeA.getId(), gidA)) {
            while (s.poll(Duration.ofSeconds(5)) != null) { /* drain */ }
        }

        // Update SAME joke to version B (same jokeId, different content → different hash)
        slowAllDone = new CountDownLatch(1);
        slowFirstEmitted = new CountDownLatch(1);
        Joke jokeB = jokeService.updateEditorFields(jokeA.getId(), "Setup: ", "Wersja B puenta", jokeA.getVersion());

        // Start generation for same joke, now with version B content
        String gidB = client.startGeneration(jokeB.getId());

        assertThat(gidB)
                .as("different content version must yield a new generationId")
                .isNotEqualTo(gidA);

        // Wait for B to complete
        boolean doneB = slowAllDone.await(5, TimeUnit.SECONDS);
        assertThat(doneB).isTrue();
        try (SseStream s = client.openStream(jokeB.getId(), gidB)) {
            while (s.poll(Duration.ofSeconds(5)) != null) { /* drain */ }
        }

        // Version A candidates: all 3 contain "Wersja A puenta", none contain "Wersja B puenta"
        var candidatesA = candidateRepository.findByGenerationIdOrderById(gidA);
        assertThat(candidatesA).hasSize(3);
        assertThat(candidatesA)
                .as("candidates for version A must reference A's ending text")
                .allMatch(c -> c.getPunchline().contains("Wersja A puenta"));

        // Version B candidates: all 3 contain "Wersja B puenta", none contain "Wersja A puenta"
        var candidatesB = candidateRepository.findByGenerationIdOrderById(gidB);
        assertThat(candidatesB).hasSize(3);
        assertThat(candidatesB)
                .as("candidates for version B must reference B's ending text, not A's")
                .allMatch(c -> c.getPunchline().contains("Wersja B puenta")
                        && !c.getPunchline().contains("Wersja A puenta"));
    }

    // -------------------------------------------------------------------------
    // 6. Generation completes without connected client; candidates are saved
    // -------------------------------------------------------------------------

    @Test
    void generationSavesCandidatesWithoutConnectedClient() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Żart bez klienta", Instant.now()));

        String generationId = client.startGeneration(joke.getId());

        // Wait for generation to complete WITHOUT connecting to SSE stream
        boolean done = slowAllDone.await(5, TimeUnit.SECONDS);
        assertThat(done)
                .as("generation must complete even without a connected SSE client")
                .isTrue();

        // Candidates must be in DB
        var candidates = candidateRepository.findByGenerationIdOrderById(generationId);
        assertThat(candidates)
                .as("candidates must be saved even without an SSE client")
                .hasSize(3);
    }

    // -------------------------------------------------------------------------
    // 7. Second start for same version while RUNNING → same generationId (no new LLM call)
    // -------------------------------------------------------------------------

    @Test
    void secondStartForSameVersionWhileRunningReturnsSameId() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Żart deduplikacji", Instant.now()));

        // Start first generation
        String gid1 = client.startGeneration(joke.getId());

        // Connect to get first event (proves it's RUNNING)
        boolean gotFirst = slowFirstEmitted.await(5, TimeUnit.SECONDS);
        assertThat(gotFirst).isTrue();

        // Second start while RUNNING
        String gid2 = client.startGeneration(joke.getId());

        assertThat(gid2)
                .as("second start while RUNNING must return same generationId — no new generation")
                .isEqualTo(gid1);

        // Drain
        try (SseStream s = client.openStream(joke.getId(), gid1)) {
            while (s.poll(Duration.ofSeconds(5)) != null) { /* drain */ }
        }
    }
}
