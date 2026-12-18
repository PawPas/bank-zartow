package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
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

/**
 * Degradation test for T-038: when {@link CandidateWriteService#saveOrFind} throws,
 * the SSE proposal event is still delivered with {@code candidateId=null}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class CandidatePersistenceDegradationIT {

    @LocalServerPort
    private int port;

    @MockitoBean
    private CandidateWriteService candidateWriteService;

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
        registry.add("app.post.alternate-endings.mock-count", () -> "3");
        registry.add("app.post.alternate-endings.mock-interval", () -> "0ms");
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @BeforeEach
    void configureMockToFail() {
        Mockito.when(candidateWriteService.saveOrFind(anyString(), any(), anyString(), anyString(), any(), any()))
                .thenThrow(new RuntimeException("simulated DB failure"));
    }

    @BeforeEach
    void clearData() {
        candidateRepository.deleteAll();
        jokeRepository.deleteAll();
    }

    @Test
    void candidateSaveFailureDoesNotBlockSseProposalEvent() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Zart z bledem zapisu", Instant.now()));

        String generationId = client.startGeneration(joke.getId());
        List<SseEvent> events = new ArrayList<>();
        try (SseStream stream = client.openStream(joke.getId(), generationId)) {
            SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(5))) != null) {
                if ("proposal".equals(event.name())) {
                    events.add(event);
                }
            }
        }

        // SSE events are delivered even though save failed
        assertThat(events).hasSize(3);
        assertThat(events.stream().map(SseEvent::name)).containsOnly("proposal");

        // Each event still carries the proposal text
        for (SseEvent e : events) {
            String text = JsonPath.read(e.data(), "$.text");
            assertThat(text).isNotBlank();
        }

        // candidateId is null on the degraded path
        for (SseEvent e : events) {
            Object candidateId = JsonPath.read(e.data(), "$.candidateId");
            assertThat(candidateId).isNull();
        }
    }

    // -------------------------------------------------------------------------

    private SseTestClient authenticatedClient() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        return client;
    }
}
