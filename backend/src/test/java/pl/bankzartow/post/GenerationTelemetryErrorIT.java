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
import pl.bankzartow.arena.JokeCandidateRepository;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;

/**
 * Integration tests for T-048: telemetry is recorded even when generation ends in error.
 * mock-count=4 with max-count=3 triggers LimitExceeded after 3 proposals.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class GenerationTelemetryErrorIT {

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
        // mock-count=4 and max-count=3 → 3 proposals accepted, then LimitExceeded
        registry.add("app.post.alternate-endings.mock-count", () -> "4");
        registry.add("app.post.alternate-endings.max-count", () -> "3");
        registry.add("app.post.alternate-endings.mock-interval", () -> "0ms");
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @BeforeEach
    void clearData() {
        telemetryRepository.deleteAll();
        candidateRepository.deleteAll();
        jokeRepository.deleteAll();
    }

    @Test
    void errorDuringGenerationSavesTelemetryWithErrorTypeAndNoJokeContent() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Test error scenario", Instant.now()));
        drainSse(client, joke.getId());

        List<GenerationTelemetry> all = telemetryRepository.findAll();
        assertThat(all).hasSize(1);
        GenerationTelemetry t = all.get(0);
        assertThat(t.getErrorType()).isEqualTo("limitExceeded");
        assertThat(t.getCandidateCount()).isEqualTo(3);
        assertThat(t.getGenerationId()).isNotNull().isNotBlank();
        // No joke content in any telemetry field
        assertThat(Optional.ofNullable(t.getWriterModel()).orElse("")).doesNotContain("Test error");
        assertThat(Optional.ofNullable(t.getErrorType()).orElse("")).doesNotContain("Test error");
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
