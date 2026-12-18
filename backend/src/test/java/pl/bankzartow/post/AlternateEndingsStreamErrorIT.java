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
 * Verifies that a source error reaches the client as a named {@code error} SSE event —
 * the stream never closes silently.
 *
 * <p>The custom generator emits one item synchronously, then immediately fails. The core
 * maps the failure to {@link AlternateEndingsException.SourceFailed} and the controller
 * sends {@code event: error} with {@code errorType: "sourceFailed"}. Because
 * {@link reactor.core.publisher.Flux#concat} fires synchronously, the error event is
 * buffered by {@link org.springframework.web.servlet.mvc.method.annotation.SseEmitter}'s
 * early-send buffer and flushed once the async context is initialised — no scheduler needed.
 *
 * <p>The timeout error path is covered by {@link AlternateEndingsStreamTimeoutIT}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class,
        AlternateEndingsStreamErrorIT.MockConfig.class})
class AlternateEndingsStreamErrorIT {

    @TestConfiguration
    static class MockConfig {
        @Primary
        @Bean
        AlternateEndingsGenerator failAfterOneGenerator() {
            return request -> Flux.concat(
                    Flux.just(new GenerationEvent.EndingProposed(new AlternateEnding("Pierwsza propozycja"))),
                    Flux.error(new RuntimeException("simulated source failure")));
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

    @Test
    void sourceErrorIsSentAsNamedErrorEvent() throws Exception {
        SseTestClient client = authenticatedClient();
        Joke joke = jokeRepository.save(new Joke("Zart z blednym zrodlem", Instant.now()));

        SseEvent proposalEvent;
        SseEvent errorEvent;
        try (SseStream stream = client.openSseStream(
                "/api/jokes/" + joke.getId() + "/alternate-endings/stream")) {
            assertThat(stream.statusCode).isEqualTo(200);
            proposalEvent = stream.poll(Duration.ofSeconds(5));
            errorEvent = stream.poll(Duration.ofSeconds(5));
            stream.waitForEnd(Duration.ofSeconds(5));
        }

        assertThat(proposalEvent)
                .as("one proposal must arrive before the source error")
                .isNotNull();
        assertThat(proposalEvent.name()).isEqualTo("proposal");

        assertThat(errorEvent)
                .as("source error must produce a named error SSE event, not silent close")
                .isNotNull();
        assertThat(errorEvent.name()).isEqualTo("error");
        assertThat((String) JsonPath.read(errorEvent.data(), "$.errorType"))
                .isEqualTo("sourceFailed");
    }
}
