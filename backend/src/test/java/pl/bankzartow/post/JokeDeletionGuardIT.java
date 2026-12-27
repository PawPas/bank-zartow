package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
import pl.bankzartow.arena.JokeCandidateRepository;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;
import pl.bankzartow.joke.JokeService;
import reactor.core.publisher.Flux;

/**
 * Integration test for T-127: a generation that emits proposals after the source joke is
 * deleted must not create any arena-candidate rows (guard in AlternateEndingSseController).
 *
 * <p>The mock generator blocks before emitting any event until the test signals it.
 * This guarantees all events flow only after the joke (and its generation_job) is deleted,
 * making the guard fire unconditionally for every proposal.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class,
        JokeDeletionGuardIT.GatedGeneratorConfig.class})
class JokeDeletionGuardIT {

    static volatile CountDownLatch generationSubscribed = new CountDownLatch(1);
    static volatile CountDownLatch okToEmit = new CountDownLatch(1);
    static volatile CountDownLatch allDone = new CountDownLatch(1);

    @TestConfiguration
    static class GatedGeneratorConfig {
        @Primary
        @Bean
        AlternateEndingsGenerator gatedThreeProposalGenerator() {
            return new AlternateEndingsGenerator() {
                @Override
                public Flux<GenerationEvent> generate(AlternateEndingsRequest request) {
                    // Flux.defer so the lambda runs on the subscription thread (boundedElastic).
                    // We signal readiness, then block until the test thread releases the gate.
                    // After the gate opens, 3 proposals are emitted synchronously.
                    return Flux.<GenerationEvent>defer(() -> {
                        generationSubscribed.countDown();
                        try {
                            okToEmit.await(10, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return Flux.error(new RuntimeException("gated generator interrupted"));
                        }
                        return Flux.range(1, 3)
                                .map(i -> (GenerationEvent) new GenerationEvent.EndingProposed(
                                        new AlternateEnding("Guard variant " + i)));
                    }).doOnComplete(() -> allDone.countDown());
                }

                @Override public String writerModelName()     { return "mock"; }
                @Override public String writerPromptVersion()  { return "mock"; }
                @Override public String criticModelName()     { return "mock"; }
                @Override public String criticPromptVersion()  { return "mock"; }
            };
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;
    @Autowired
    private JokeService jokeService;
    @Autowired
    private JokeCandidateRepository candidateRepository;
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
        registry.add("app.post.anthropic.enabled", () -> "false");
        registry.add("app.post.alternate-endings.mock-interval", () -> "0ms");
    }

    @BeforeEach
    void clean() {
        candidateRepository.deleteAll();
        generationJobRepository.deleteAll();
        jokeRepository.deleteAll();
        generationSubscribed = new CountDownLatch(1);
        okToEmit = new CountDownLatch(1);
        allDone = new CountDownLatch(1);
    }

    @Test
    void proposalsEmittedAfterJokeDeletionDoNotCreateArenaCandidates() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());

        Joke joke = jokeRepository.save(new Joke("Żart strażniczki", Instant.now()));
        String generationId = client.startGeneration(joke.getId());

        // Wait until the background generation has subscribed and is waiting at the gate.
        assertThat(generationSubscribed.await(5, TimeUnit.SECONDS))
                .as("background generation must subscribe").isTrue();

        // Delete the joke while the generation holds — this removes the generation_job
        // via post.JokeDeletionListener (synchronous @EventListener, same transaction).
        jokeService.delete(joke.getId(), joke.getVersion());

        // Release the gate: proposals now flow, but the job is already gone.
        // The guard in AlternateEndingSseController will return early for every proposal.
        okToEmit.countDown();

        // Wait for the generator to complete.
        assertThat(allDone.await(5, TimeUnit.SECONDS))
                .as("generation must complete after gate opens").isTrue();

        // Let the subscribe callbacks finish (they run on a different thread).
        Thread.sleep(200);

        // No arena candidates must exist for this generationId.
        assertThat(candidateRepository.findByGenerationIdOrderById(generationId))
                .as("guard must have blocked all three proposals: job was gone before any event fired")
                .isEmpty();

        // The generation_job itself must be gone (deleted by post.JokeDeletionListener).
        assertThat(generationJobRepository.findById(generationId)).isEmpty();
    }
}
