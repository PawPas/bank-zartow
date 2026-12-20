package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;
import pl.bankzartow.post.SseTestClient.SseEvent;
import pl.bankzartow.post.SseTestClient.SseStream;

/**
 * Verifies that a failure when persisting generation_result does not block SSE emission:
 * proposals still arrive with resultId=null (the try/catch in the controller swallows the error).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class AlternateEndingSseSaveFailIT {

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private LoginTokenService tokenService;

    @MockitoSpyBean
    private GenerationResultRepository generationResultRepository;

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
    void setUp() {
        jokeRepository.deleteAll();
        reset(generationResultRepository);
        doThrow(new RuntimeException("simulated DB failure on generation_result save"))
                .when(generationResultRepository).save(any());
    }

    @Test
    void generationResultSaveFailureDoesNotBlockProposalEmission() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        Joke joke = jokeRepository.save(new Joke("Zart do puent", Instant.now()));

        String generationId = client.startGeneration(joke.getId());

        List<SseEvent> events = new ArrayList<>();
        try (SseStream stream = client.openStream(joke.getId(), generationId)) {
            SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(5))) != null) {
                events.add(event);
            }
        }

        List<SseEvent> proposalEvents = events.stream()
                .filter(e -> "proposal".equals(e.name()))
                .toList();
        assertThat(proposalEvents)
                .as("all 3 proposals must arrive even when generation_result save fails")
                .hasSize(3);
        for (SseEvent e : proposalEvents) {
            String text = JsonPath.read(e.data(), "$.text");
            assertThat(text).isNotBlank();
            Object resultId = JsonPath.read(e.data(), "$.resultId");
            assertThat(resultId)
                    .as("resultId must be null when generation_result save fails")
                    .isNull();
        }
    }
}
