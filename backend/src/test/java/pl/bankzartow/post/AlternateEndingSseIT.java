package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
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
 * Integration tests for the SSE endpoint: normal stream, pre-stream 404, joke-not-mutated
 * contract, and unauthenticated access. The mock generator (3 proposals, instant interval)
 * is the active source — no real AI provider.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class AlternateEndingSseIT {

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

    private SseTestClient authenticatedClient() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        return client;
    }

    private Joke saveJoke(String content) {
        return jokeRepository.save(new Joke(content, Instant.now()));
    }

    @Test
    void normalStreamDeliversProposalEventsFromMock() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = saveJoke("Zart do puent");

        String generationId = client.startGeneration(joke.getId());
        assertThat(generationId).isNotBlank();

        List<SseEvent> events = new ArrayList<>();
        try (SseStream stream = client.openStream(joke.getId(), generationId)) {
            assertThat(stream.statusCode).isEqualTo(200);
            assertThat(stream.contentType).contains("text/event-stream");

            SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(5))) != null) {
                events.add(event);
            }
        }

        List<SseEvent> proposalEvents = events.stream()
                .filter(e -> "proposal".equals(e.name()))
                .toList();
        assertThat(proposalEvents).hasSize(3);
        for (SseEvent e : proposalEvents) {
            String text = JsonPath.read(e.data(), "$.text");
            assertThat(text).isNotBlank();
        }
        assertThat(events.stream().anyMatch(e -> "stage".equals(e.name()))).isTrue();
    }

    @Test
    void jokeContentAndVersionUnchangedAfterStream() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = saveJoke("Oryginalny zart");
        long versionBefore = joke.getVersion();
        String contentBefore = joke.getContent();

        String generationId = client.startGeneration(joke.getId());
        try (SseStream stream = client.openStream(joke.getId(), generationId)) {
            SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(5))) != null) { /* drain */ }
        }

        Joke after = jokeRepository.findById(joke.getId()).orElseThrow();
        assertThat(after.getContent())
                .as("SSE stream must not change joke content")
                .isEqualTo(contentBefore);
        assertThat(after.getVersion())
                .as("SSE stream must not change joke version")
                .isEqualTo(versionBefore);
    }

    @Test
    void missingJokeReturns404OnStart() throws Exception {
        SseTestClient client = authenticatedClient();

        HttpResponse<String> response = client.post(
                "/api/jokes/999999/alternate-endings/start", "{}");

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type").orElse(""))
                .as("404 must use ProblemDetail media type")
                .contains("application/problem+json");
        assertThat(((Number) JsonPath.read(response.body(), "$.status")).intValue())
                .isEqualTo(404);
    }

    @Test
    void wrongJokeIdInPathReturns404OnStream() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = saveJoke("Zart do puent");
        Joke otherJoke = saveJoke("Inny zart");

        String generationId = client.startGeneration(joke.getId());

        HttpResponse<String> response = client.get(
                "/api/jokes/" + otherJoke.getId()
                + "/alternate-endings/stream?generationId=" + generationId);

        assertThat(response.statusCode()).isEqualTo(404);
    }

    @Test
    void unknownGenerationIdReturns404OnStream() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = saveJoke("Zart anonimowy");

        HttpResponse<String> response = client.get(
                "/api/jokes/" + joke.getId() + "/alternate-endings/stream?generationId=nonexistent");

        assertThat(response.statusCode()).isEqualTo(404);
    }

    @Test
    void unauthenticatedAccessReturns401() throws Exception {
        SseTestClient anonymous = new SseTestClient(port);
        Joke joke = saveJoke("Zart anonimowy");

        // GET /stream needs no CSRF so the auth check runs directly → 401
        HttpResponse<String> response = anonymous.get(
                "/api/jokes/" + joke.getId() + "/alternate-endings/stream?generationId=test");

        assertThat(response.statusCode()).isEqualTo(401);
    }
}
