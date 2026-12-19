package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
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
import pl.bankzartow.arena.JokeCandidate;
import pl.bankzartow.arena.JokeCandidateRepository;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;
import pl.bankzartow.post.SseTestClient.SseEvent;
import pl.bankzartow.post.SseTestClient.SseStream;

import java.time.Duration;
import java.util.List;
import java.util.ArrayList;

/**
 * T-055: proves prompt_version flows end-to-end through the real SSE generation path into the
 * persisted JokeCandidate — not just an entity round-trip (JokeCandidateIT) with a hardcoded
 * literal. MockAlternateEndingsGenerator.writerPromptVersion() returns null by default (it is
 * not the Anthropic adapter), so this test overrides the generator bean with a thin wrapper that
 * reports a real-looking version string, proving the controller actually reads and forwards
 * {@code alternateEndingsService.writerPromptVersion()} rather than silently dropping it.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class,
        CandidatePersistencePromptVersionIT.VersionedGeneratorConfig.class})
class CandidatePersistencePromptVersionIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private JokeCandidateRepository candidateRepository;

    @Autowired
    private LoginTokenService tokenService;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        AuthTestFixtures.registerMagicLinkProperties(registry);
        registry.add("app.magic-link.rate.confirm-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
        registry.add("app.post.alternate-endings.mock-count", () -> "2");
        registry.add("app.post.alternate-endings.mock-interval", () -> "0ms");
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @BeforeEach
    void clearData() {
        candidateRepository.deleteAll();
        jokeRepository.deleteAll();
    }

    @Test
    void persistedCandidateCarriesRealWriterPromptVersionFromGenerator() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        Joke joke = jokeRepository.save(new Joke("Zart do testu prompt_version", Instant.now()));

        String generationId = client.startGeneration(joke.getId());
        List<SseEvent> events = new ArrayList<>();
        try (SseStream stream = client.openStream(joke.getId(), generationId)) {
            SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(5))) != null) {
                if ("proposal".equals(event.name())) {
                    events.add(event);
                }
            }
        }
        assertThat(events).hasSize(2);

        List<Long> candidateIds = events.stream()
                .map(e -> ((Number) JsonPath.read(e.data(), "$.candidateId")).longValue())
                .toList();
        assertThat(candidateIds).doesNotContainNull();

        List<JokeCandidate> candidates = candidateRepository.findByOwnerUserId(AuthTestFixtures.EMAIL);
        assertThat(candidates).hasSize(2);
        assertThat(candidates).allMatch(c -> "writer/v1-test".equals(c.getPromptVersion()));
    }

    @TestConfiguration
    static class VersionedGeneratorConfig {

        @Bean
        @Primary
        AlternateEndingsGenerator versionedMockGenerator(AlternateEndingsProperties properties) {
            MockAlternateEndingsGenerator delegate =
                    new MockAlternateEndingsGenerator(properties.mockCount(), properties.mockInterval());
            return new AlternateEndingsGenerator() {
                @Override
                public reactor.core.publisher.Flux<GenerationEvent> generate(
                        AlternateEndingsRequest request) {
                    return delegate.generate(request);
                }

                @Override
                public String writerPromptVersion() {
                    return "writer/v1-test";
                }
            };
        }
    }
}
