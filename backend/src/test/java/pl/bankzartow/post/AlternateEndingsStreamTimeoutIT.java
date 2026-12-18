package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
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
 * Verifies that a generation timeout reaches the client as a named {@code error} SSE event.
 *
 * <p>The custom generator never emits ({@link Flux#never()}). With {@code timeout=200ms},
 * {@link AlternateEndingsService} fires {@link AlternateEndingsException.Timeout} on the
 * Reactor parallel scheduler and the controller sends {@code event: error} with
 * {@code errorType: "timeout"}, then completes the stream.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class,
        AlternateEndingsStreamTimeoutIT.MockConfig.class})
class AlternateEndingsStreamTimeoutIT {

    @TestConfiguration
    static class MockConfig {
        @Primary
        @Bean
        AlternateEndingsGenerator hangingGenerator() {
            return request -> Flux.<GenerationEvent>never();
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
        registry.add("app.post.alternate-endings.timeout", () -> "200ms");
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @BeforeEach
    void clearJokes() {
        jokeRepository.deleteAll();
    }

    @Test
    void timeoutIsSentAsNamedErrorEvent() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        Joke joke = jokeRepository.save(new Joke("Zart z timeoutem", Instant.now()));

        SseEvent errorEvent;
        try (SseStream stream = client.openSseStream(
                "/api/jokes/" + joke.getId() + "/alternate-endings/stream")) {
            assertThat(stream.statusCode).isEqualTo(200);
            // Generator never emits; the 200ms service timeout fires and sends the error event.
            errorEvent = stream.poll(Duration.ofSeconds(5));
            stream.waitForEnd(Duration.ofSeconds(5));
        }

        assertThat(errorEvent)
                .as("generation timeout must produce a named error SSE event, not silent close")
                .isNotNull();
        assertThat(errorEvent.name()).isEqualTo("error");
        assertThat((String) JsonPath.read(errorEvent.data(), "$.errorType"))
                .isEqualTo("timeout");
    }
}
