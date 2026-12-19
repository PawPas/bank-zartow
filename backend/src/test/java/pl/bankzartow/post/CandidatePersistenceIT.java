package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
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
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.arena.CandidateOrigin;
import pl.bankzartow.arena.CandidateStatus;
import pl.bankzartow.arena.JokeCandidate;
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
 * Integration tests for T-038: each SSE proposal creates a JokeCandidate row,
 * and duplicate requests for the same owner do not produce duplicate rows.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class CandidatePersistenceIT {

    @LocalServerPort
    private int port;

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
    void clearData() {
        candidateRepository.deleteAll();
        jokeRepository.deleteAll();
    }

    @Test
    void eachProposalInSseCreatesOneJokeCandidate() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Zart do testowania kandydatow", Instant.now()));

        List<SseEvent> events = drainSse(client, joke.getId());

        assertThat(events).hasSize(3);

        List<Long> eventCandidateIds = events.stream()
                .map(e -> ((Number) JsonPath.read(e.data(), "$.candidateId")).longValue())
                .toList();
        assertThat(eventCandidateIds).doesNotContainNull();

        List<JokeCandidate> candidates = candidateRepository.findByOwnerUserId(AuthTestFixtures.EMAIL);
        assertThat(candidates).hasSize(3);
        assertThat(candidates).allMatch(c -> c.getOrigin() == CandidateOrigin.AI_GENERATED);
        assertThat(candidates).allMatch(c -> c.getStatus() == CandidateStatus.GENERATED);

        List<Long> dbIds = candidates.stream().map(JokeCandidate::getId).toList();
        assertThat(dbIds).containsExactlyInAnyOrderElementsOf(eventCandidateIds);
    }

    @Test
    void duplicateRequestForSameOwnerDoesNotCreateDuplicateCandidates() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Zart idempotentny", Instant.now()));

        List<SseEvent> firstRun = drainSse(client, joke.getId());
        List<SseEvent> secondRun = drainSse(client, joke.getId());

        assertThat(firstRun).hasSize(3);
        assertThat(secondRun).hasSize(3);

        // Both runs produce events with candidateIds
        List<Long> firstIds = firstRun.stream()
                .map(e -> ((Number) JsonPath.read(e.data(), "$.candidateId")).longValue())
                .sorted().toList();
        List<Long> secondIds = secondRun.stream()
                .map(e -> ((Number) JsonPath.read(e.data(), "$.candidateId")).longValue())
                .sorted().toList();

        // Idempotency: same candidate ids returned, no duplicate rows
        assertThat(secondIds).isEqualTo(firstIds);
        assertThat(candidateRepository.findByOwnerUserId(AuthTestFixtures.EMAIL)).hasSize(3);
    }

    // -------------------------------------------------------------------------

    private SseTestClient authenticatedClient() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        return client;
    }

    private List<SseEvent> drainSse(SseTestClient client, long jokeId) throws Exception {
        String generationId = client.startGeneration(jokeId);
        List<SseEvent> events = new ArrayList<>();
        try (SseStream stream = client.openStream(jokeId, generationId)) {
            SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(5))) != null) {
                if ("proposal".equals(event.name())) {
                    events.add(event);
                }
            }
        }
        return events;
    }
}
