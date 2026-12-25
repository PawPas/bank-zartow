package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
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

/**
 * Integration tests for the version-check gate on {@code POST /{id}/alternate-endings/start}.
 * Verifies: stale version → 409 / zero job created; correct version → job created;
 * missing version field → backward-compatible (no check, job created).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class AlternateEndingVersionCheckIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private GenerationJobRepository generationJobRepository;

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
        generationJobRepository.deleteAll();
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
    void rejectsStartWithStaleVersion() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = saveJoke("Żart do wersjonowania");
        long staleVersion = joke.getVersion() + 999;

        int status = client.startGenerationExpectingStatus(joke.getId(), staleVersion);

        assertThat(status).as("stale version must return 409").isEqualTo(409);
        assertThat(generationJobRepository.count())
                .as("no GenerationJob must be created on 409")
                .isZero();
    }

    @Test
    void acceptsStartWithCurrentVersion() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = saveJoke("Żart z poprawną wersją");

        String generationId = client.startGenerationWithVersion(joke.getId(), joke.getVersion());

        assertThat(generationId).isNotBlank();
        assertThat(generationJobRepository.count())
                .as("exactly one GenerationJob must be created")
                .isEqualTo(1);
    }

    @Test
    void acceptsStartWithoutVersionField() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = saveJoke("Żart bez pola wersji");

        // Legacy call: empty body, no version → backward-compatible
        String generationId = client.startGeneration(joke.getId());

        assertThat(generationId).isNotBlank();
        assertThat(generationJobRepository.count())
                .as("job must be created when version is omitted")
                .isEqualTo(1);
    }

    @Test
    void contentUsedByGenerationMatchesJokeAtStartTime() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = saveJoke("Oryginalny wstęp");
        long versionAtStart = joke.getVersion();

        // Start generation with the current version
        String generationId = client.startGenerationWithVersion(joke.getId(), versionAtStart);
        assertThat(generationId).isNotBlank();

        // The GenerationJob was created — verify the joke itself was not mutated
        // by the generation pipeline (buildRequest captures content once at start).
        Joke after = jokeRepository.findById(joke.getId()).orElseThrow();
        assertThat(after.getContent())
                .as("generation must not modify joke content")
                .isEqualTo("Oryginalny wstęp");
        assertThat(after.getVersion())
                .as("generation must not bump joke version")
                .isEqualTo(versionAtStart);
    }
}
