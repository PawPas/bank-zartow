package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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
import pl.bankzartow.post.SseTestClient.SseStream;
import reactor.core.publisher.Flux;

/**
 * Verifies that closing the SSE connection does NOT cancel the background generation.
 * T-068 changed the criterion: a client disconnect detaches the SSE observer from the
 * replay sink but leaves the background generation running to completion.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class,
        AlternateEndingsStreamCancelIT.MockConfig.class})
class AlternateEndingsStreamCancelIT {

    static final AtomicBoolean cancelled = new AtomicBoolean(false);
    static final CountDownLatch firstEmitted = new CountDownLatch(1);
    static final CountDownLatch generationDone = new CountDownLatch(1);

    @TestConfiguration
    static class MockConfig {
        @Primary
        @Bean
        AlternateEndingsGenerator slowCancellableGenerator() {
            // 3 proposals (within maxCount=5) so the generation completes naturally without
        // the service firing LimitExceeded (which would cancel the upstream).
        return request -> Flux.range(1, 3)
                    .map(i -> (GenerationEvent) new GenerationEvent.EndingProposed(
                            new AlternateEnding("Propozycja " + i)))
                    .delayElements(Duration.ofMillis(100))
                    .doOnNext(ignored -> firstEmitted.countDown())
                    .doOnComplete(() -> generationDone.countDown())
                    .doOnCancel(() -> cancelled.set(true));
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
        cancelled.set(false);
    }

    @Test
    void clientDisconnectDoesNotCancelBackgroundGeneration() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        Joke joke = jokeRepository.save(new Joke("Zart do anulowania", Instant.now()));

        String generationId = client.startGeneration(joke.getId());
        SseStream stream = client.openStream(joke.getId(), generationId);

        // Wait for the first proposal to arrive
        boolean gotFirst = firstEmitted.await(5, TimeUnit.SECONDS);
        assertThat(gotFirst).as("first proposal must arrive within 5 s").isTrue();
        stream.poll(Duration.ofSeconds(1));

        // Simulate client disconnect
        stream.close();

        // Generation must complete even without a connected client
        boolean done = generationDone.await(5, TimeUnit.SECONDS);
        assertThat(done).as("background generation must complete after client disconnect").isTrue();

        assertThat(cancelled.get())
                .as("closing the SSE connection must NOT cancel the background generation")
                .isFalse();
    }
}
