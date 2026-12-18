package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;
import pl.bankzartow.post.SseTestClient.SseEvent;
import pl.bankzartow.post.SseTestClient.SseStream;
import reactor.core.publisher.Flux;

/**
 * Verifies the SSE heartbeat: comment events keep the connection alive during generation
 * and stop once the stream ends.
 *
 * <p>The generator delays 450 ms before emitting one proposal. With a 100 ms heartbeat
 * interval, four heartbeat comments arrive before the proposal. After {@code complete()},
 * the heartbeat is disposed and no further comments can follow the proposal.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class,
        AlternateEndingsStreamHeartbeatIT.MockConfig.class})
class AlternateEndingsStreamHeartbeatIT {

    @TestConfiguration
    static class MockConfig {
        @Primary
        @Bean
        AlternateEndingsGenerator delayedSingleProposalGenerator() {
            return request -> Flux.range(1, 1)
                    .map(i -> (GenerationEvent) new GenerationEvent.EndingProposed(
                            new AlternateEnding("Propozycja " + i)))
                    .delayElements(Duration.ofMillis(450));
        }
    }

    @LocalServerPort
    private int port;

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
        registry.add("app.post.alternate-endings.heartbeat-interval", () -> "100ms");
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @BeforeEach
    void clearJokes() {
        jokeRepository.deleteAll();
    }

    private SseTestClient authenticatedClient() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        return client;
    }

    private List<SseEvent> collectAll(SseStream stream) throws InterruptedException {
        List<SseEvent> events = new ArrayList<>();
        SseEvent event;
        while ((event = stream.poll(Duration.ofSeconds(5))) != null) {
            events.add(event);
        }
        return events;
    }

    @Test
    void heartbeatCommentEventArrivesBeforeFirstProposal() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Zart z heartbeatem", Instant.now()));

        List<SseEvent> events;
        try (SseStream stream = client.openSseStream(
                "/api/jokes/" + joke.getId() + "/alternate-endings/stream")) {
            assertThat(stream.statusCode).isEqualTo(200);
            events = collectAll(stream);
            stream.waitForEnd(Duration.ofSeconds(5));
        }

        int firstProposalIndex = -1;
        for (int i = 0; i < events.size(); i++) {
            if ("proposal".equals(events.get(i).name())) {
                firstProposalIndex = i;
                break;
            }
        }
        assertThat(firstProposalIndex)
                .as("proposal must appear in the event list")
                .isGreaterThan(-1);
        assertThat(events.subList(0, firstProposalIndex))
                .as("at least one heartbeat comment must arrive before the first proposal")
                .anyMatch(e -> e.name() == null);
    }

    @Test
    void heartbeatStopsAfterStreamCompletes() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Zart po zakonczeniu heartbeatu", Instant.now()));

        List<SseEvent> events;
        try (SseStream stream = client.openSseStream(
                "/api/jokes/" + joke.getId() + "/alternate-endings/stream")) {
            assertThat(stream.statusCode).isEqualTo(200);
            events = collectAll(stream);
            stream.waitForEnd(Duration.ofSeconds(5));
        }

        // The last event must be the proposal, not a heartbeat comment.
        // After complete() the heartbeat is disposed; the next heartbeat interval (at ~500ms)
        // cannot fire on the closed emitter.
        assertThat(events)
                .as("stream must have produced at least one event")
                .isNotEmpty();
        assertThat(events.get(events.size() - 1).name())
                .as("last SSE event must be the proposal, not a heartbeat comment (name=null)")
                .isEqualTo("proposal");
    }
}
