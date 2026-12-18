package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.arena.JokeCandidateRepository;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;
import pl.bankzartow.post.SseTestClient.SseEvent;
import pl.bankzartow.post.SseTestClient.SseStream;

/**
 * Degradation test for T-056: when LlmCallRepository.save() throws,
 * the SSE generation still completes with proposals (telemetry failure is silent).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class LlmCallTelemetryDegradationIT {

    @LocalServerPort
    private int port;

    @MockitoBean
    private LlmCallRepository llmCallRepository;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private JokeCandidateRepository candidateRepository;

    @Autowired
    private LoginTokenService tokenService;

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
    void configureMockToFail() {
        doThrow(new RuntimeException("simulated telemetry DB failure"))
                .when(llmCallRepository).save(any());
    }

    @BeforeEach
    void clearData() {
        candidateRepository.deleteAll();
        jokeRepository.deleteAll();
    }

    @Test
    void telemetrySaveFailureDoesNotBlockSseProposals() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Zart z bledem telemetrii", Instant.now()));

        List<SseEvent> events = new ArrayList<>();
        try (SseStream stream = client.openSseStream(
                "/api/jokes/" + joke.getId() + "/alternate-endings/stream")) {
            SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(5))) != null) {
                if ("proposal".equals(event.name())) {
                    events.add(event);
                }
            }
        }

        // SSE proposals are delivered even though telemetry save failed
        assertThat(events).hasSize(2);
        assertThat(events.stream().map(SseEvent::name)).containsOnly("proposal");
    }

    private SseTestClient authenticatedClient() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        return client;
    }
}
