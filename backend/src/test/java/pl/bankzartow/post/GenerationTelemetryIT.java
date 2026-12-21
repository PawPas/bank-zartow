package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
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
import pl.bankzartow.arena.JokeCandidate;
import pl.bankzartow.arena.JokeCandidateRepository;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;

/**
 * Integration tests for T-048: generation telemetry is recorded per generation run.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class GenerationTelemetryIT {

    @LocalServerPort
    private int port;

    @Autowired
    private GenerationTelemetryRepository telemetryRepository;

    @Autowired
    private JokeCandidateRepository candidateRepository;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private LoginTokenService tokenService;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        AuthTestFixtures.registerMagicLinkProperties(registry);
        registry.add("app.magic-link.rate.confirm-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
        registry.add("app.post.alternate-endings.mock-count", () -> "3");
        registry.add("app.post.alternate-endings.mock-interval", () -> "0ms");
        registry.add("app.post.anthropic.enabled", () -> "false");
        registry.add("app.post.pipeline.analyzer-enabled", () -> "false");
        registry.add("app.post.pipeline.critic-enabled", () -> "false");
        registry.add("app.post.pipeline.doctor-enabled", () -> "false");
    }

    @BeforeEach
    void clearData() {
        telemetryRepository.deleteAll();
        candidateRepository.deleteAll();
        jokeRepository.deleteAll();
    }

    @Test
    void successfulGenerationSavesTelemetryWithCorrectFields() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Test zart", Instant.now()));
        drainSse(client, joke.getId());

        List<GenerationTelemetry> all = telemetryRepository.findAll();
        assertThat(all).hasSize(1);
        GenerationTelemetry t = all.get(0);
        assertThat(t.getGenerationId()).isNotNull().isNotBlank();
        assertThat(t.getCandidateCount()).isEqualTo(3);
        assertThat(t.getErrorType()).isNull();
        assertThat(t.getOwnerUserId()).isEqualTo(AuthTestFixtures.EMAIL);
        assertThat(t.isAnalyzerEnabled()).isFalse();
        assertThat(t.isCriticEnabled()).isFalse();
        assertThat(t.isDoctorEnabled()).isFalse();
        assertThat(t.getDurationMs()).isGreaterThanOrEqualTo(0);
        assertThat(t.getCreatedAt()).isNotNull();
    }

    @Test
    void allCandidatesFromSameGenerationShareGenerationId() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Test generationId", Instant.now()));
        drainSse(client, joke.getId());

        List<JokeCandidate> candidates = candidateRepository.findByOwnerUserId(AuthTestFixtures.EMAIL);
        assertThat(candidates).hasSize(3);
        assertThat(candidates).allMatch(c -> c.getGenerationId() != null);

        List<String> generationIds = candidates.stream()
                .map(JokeCandidate::getGenerationId)
                .distinct().toList();
        assertThat(generationIds).hasSize(1);

        // generationId in candidates matches the telemetry row
        GenerationTelemetry t = telemetryRepository.findAll().get(0);
        assertThat(generationIds.get(0)).isEqualTo(t.getGenerationId());
    }

    @Test
    void telemetryRecordsRankerOutcomeAndPoolCount() throws Exception {
        // Mock mode: critic disabled, wide pipeline not active → rankerOutcome null, poolCount 0
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Test zart ranker", Instant.now()));
        drainSse(client, joke.getId());

        GenerationTelemetry t = telemetryRepository.findAll().get(0);
        assertThat(t.getRankerOutcome()).isNull();
        assertThat(t.getRankerPoolCount()).isZero();
    }

    @Test
    void telemetryDoesNotContainJokeContent() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Zart XYZ987 unikatowy", Instant.now()));
        drainSse(client, joke.getId());

        GenerationTelemetry t = telemetryRepository.findAll().get(0);
        assertThat(t.getGenerationId()).doesNotContain("XYZ987");
        assertThat(t.getOwnerUserId()).doesNotContain("XYZ987");
        assertThat(Optional.ofNullable(t.getWriterModel()).orElse("")).doesNotContain("XYZ987");
        assertThat(Optional.ofNullable(t.getErrorType()).orElse("")).doesNotContain("XYZ987");
    }

    // -------------------------------------------------------------------------

    private SseTestClient authenticatedClient() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        return client;
    }

    private void drainSse(SseTestClient client, long jokeId) throws Exception {
        String generationId = client.startGeneration(jokeId);
        try (SseTestClient.SseStream stream = client.openStream(jokeId, generationId)) {
            SseTestClient.SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(5))) != null) {
                // drain until stream ends
            }
        }
    }
}
