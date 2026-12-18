package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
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
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;
import pl.bankzartow.post.SseTestClient.SseEvent;
import pl.bankzartow.post.SseTestClient.SseStream;

/**
 * Verifies that stage events arrive in the correct pipeline order and appear
 * before proposal events. The mock generator (3 proposals, instant interval)
 * emits stage signals 'writer' then 'critic' before the proposals.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class AlternateEndingsStreamStageIT {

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
        registry.add("app.post.alternate-endings.mock-count", () -> "3");
        registry.add("app.post.alternate-endings.mock-interval", () -> "0ms");
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @BeforeEach
    void clearJokes() {
        jokeRepository.deleteAll();
    }

    @Test
    void stageEventsArrivedBeforeProposalsInCorrectOrder() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        Joke joke = jokeRepository.save(new Joke("Zart z etapami", Instant.now()));

        List<SseEvent> events = new ArrayList<>();
        try (SseStream stream = client.openSseStream(
                "/api/jokes/" + joke.getId() + "/alternate-endings/stream")) {
            assertThat(stream.statusCode).isEqualTo(200);
            SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(5))) != null) {
                events.add(event);
            }
        }

        List<SseEvent> stageEvents = events.stream()
                .filter(e -> "stage".equals(e.name()))
                .toList();
        List<SseEvent> proposalEvents = events.stream()
                .filter(e -> "proposal".equals(e.name()))
                .toList();

        // Exactly two stage events: writer then critic.
        assertThat(stageEvents).hasSize(2);
        assertThat((String) JsonPath.read(stageEvents.get(0).data(), "$.stageName"))
                .isEqualTo("writer");
        assertThat((String) JsonPath.read(stageEvents.get(1).data(), "$.stageName"))
                .isEqualTo("critic");

        // Three proposals are present.
        assertThat(proposalEvents).hasSize(3);

        // All stage events appear before the first proposal in stream order.
        int firstProposalIndex = events.indexOf(proposalEvents.get(0));
        for (SseEvent stage : stageEvents) {
            assertThat(events.indexOf(stage))
                    .as("stage '%s' must appear before the first proposal",
                            (String) JsonPath.read(stage.data(), "$.stageName"))
                    .isLessThan(firstProposalIndex);
        }
    }
}
