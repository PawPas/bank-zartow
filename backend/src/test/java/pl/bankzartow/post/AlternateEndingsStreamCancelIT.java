package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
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
 * Verifies that closing the SSE connection cancels the Flux subscription and stops
 * generation. Uses a custom generator (10 slow proposals, 100 ms interval) so the
 * stream is still live when the client disconnects after the first event.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class,
        AlternateEndingsStreamCancelIT.MockConfig.class})
class AlternateEndingsStreamCancelIT {

    static final AtomicBoolean cancelled = new AtomicBoolean(false);
    static final CountDownLatch firstEmitted = new CountDownLatch(1);

    @TestConfiguration
    static class MockConfig {
        @Primary
        @Bean
        AlternateEndingsGenerator slowCancellableGenerator() {
            return request -> Flux.range(1, 10)
                    .map(i -> (GenerationEvent) new GenerationEvent.EndingProposed(
                            new AlternateEnding("Propozycja " + i)))
                    .delayElements(Duration.ofMillis(100))
                    .doOnNext(ignored -> firstEmitted.countDown())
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
        // firstEmitted starts at count=1 and is decremented by the generator's doOnNext.
        // Do NOT call countDown() here: that would make it reach 0 before the generator
        // emits anything, so await() returns immediately without a real event.
    }

    @Test
    void clientDisconnectCancelsStreamSubscription() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        Joke joke = jokeRepository.save(new Joke("Zart do anulowania", Instant.now()));

        SseStream stream = client.openSseStream(
                "/api/jokes/" + joke.getId() + "/alternate-endings/stream");

        // Wait for the first proposal to arrive (event-driven, no sleep)
        boolean gotFirst = firstEmitted.await(5, TimeUnit.SECONDS);
        assertThat(gotFirst).as("first proposal must arrive within 5 s").isTrue();
        // Drain the first event from the queue so we know it arrived
        stream.poll(Duration.ofSeconds(1));

        // Simulate client disconnect
        stream.close();

        // The server detects the broken write on the next send attempt.
        // Poll until the mock observes the cancel signal (up to 5 s).
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!cancelled.get() && System.nanoTime() < deadline) {
            LockSupport.parkNanos(Duration.ofMillis(20).toNanos());
        }

        assertThat(cancelled.get())
                .as("closing the SSE connection must cancel the Flux subscription")
                .isTrue();
    }
}
