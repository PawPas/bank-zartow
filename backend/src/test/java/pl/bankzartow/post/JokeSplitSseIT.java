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
import pl.bankzartow.joke.JokeService;
import pl.bankzartow.post.SseTestClient.SseEvent;
import pl.bankzartow.post.SseTestClient.SseStream;

/**
 * SSE integration tests verifying that the split boundary is used correctly when
 * building the alternate-endings request (task T-027, D-27-2, D-27-3).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class JokeSplitSseIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private JokeService jokeService;

    @Autowired
    private LoginTokenService tokenService;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("app.auth.email", () -> AuthTestFixtures.EMAIL);
        registry.add("app.public-url", () -> AuthTestFixtures.PUBLIC_URL);
        registry.add("app.magic-link.rate.confirm-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
        registry.add("app.post.alternate-endings.mock-count", () -> "3");
        registry.add("app.post.alternate-endings.mock-interval", () -> "0ms");
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @BeforeEach
    void clearData() {
        jokeRepository.deleteAll();
    }

    private SseTestClient authenticatedSseClient() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        return client;
    }

    private List<SseEvent> streamAllEvents(long jokeId) throws Exception {
        SseTestClient client = authenticatedSseClient();
        String generationId = client.startGeneration(jokeId);
        List<SseEvent> events = new ArrayList<>();
        try (SseStream stream = client.openStream(jokeId, generationId)) {
            assertThat(stream.statusCode).isEqualTo(200);
            SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(5))) != null) {
                events.add(event);
            }
        }
        return events;
    }

    @Test
    void sseControllerUsesActualSplitParts() throws Exception {
        // When split is set: SSE request uses actual intro and originalEnding.
        // The MockAlternateEndingsGenerator produces "Wariant N dla puenty: X" where
        // X = request.originalEnding(). With "Wstep\nPuenta" and split at 6
        // (W,s,t,e,p,\n = 6 code points), originalEnding = "Puenta".
        Joke joke = jokeRepository.save(new Joke("Wstep\nPuenta", Instant.now()));
        jokeService.setSplit(joke.getId(), 6, joke.getVersion());

        List<SseEvent> events = streamAllEvents(joke.getId());

        SseEvent firstProposal = events.stream()
                .filter(e -> "proposal".equals(e.name()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no proposal events in stream"));
        String firstText = JsonPath.read(firstProposal.data(), "$.text");
        assertThat(firstText)
                .as("when split is set, SSE uses the actual originalEnding (D-27-3)")
                .contains("dla puenty: Puenta");
        assertThat(firstText)
                .as("SSE must not contain the full content as originalEnding")
                .doesNotContain("dla puenty: Wstep");
    }

    @Test
    void sseControllerFallbackWhenNoSplit() throws Exception {
        // D-27-2 option (a): when split is not set, SSE uses AlternateEndingsRequest(content, "").
        // originalEnding="" → proposals end with "dla puenty: " (empty suffix).
        Joke joke = jokeRepository.save(new Joke("Wstep\nPuenta", Instant.now()));

        List<SseEvent> events = streamAllEvents(joke.getId());

        SseEvent firstProposal = events.stream()
                .filter(e -> "proposal".equals(e.name()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no proposal events in stream"));
        String firstText = JsonPath.read(firstProposal.data(), "$.text");
        assertThat(firstText)
                .as("without split, SSE uses empty originalEnding (D-27-2 option a)")
                .endsWith("dla puenty: ");
    }
}
