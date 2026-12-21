package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.time.Clock;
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
import pl.bankzartow.MutableClock;
import pl.bankzartow.TestcontainersConfiguration;
import pl.bankzartow.auth.AuthTestFixtures;
import pl.bankzartow.auth.GateFullPrerequisitesConfiguration;
import pl.bankzartow.auth.LoginTokenService;
import pl.bankzartow.joke.Joke;
import pl.bankzartow.joke.JokeRepository;
import pl.bankzartow.post.SseTestClient.SseEvent;
import pl.bankzartow.post.SseTestClient.SseStream;

/**
 * IT for T-057: LlmBudgetGuardService integration with the SSE endpoint.
 * Uses MutableClock to control the calendar month boundary.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class,
        LlmBudgetGuardIT.ClockConfig.class})
class LlmBudgetGuardIT {

    @TestConfiguration
    static class ClockConfig {
        @Primary
        @Bean
        Clock mutableClock() {
            return new MutableClock(Instant.parse("2026-06-15T12:00:00Z"));
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JokeRepository jokeRepository;

    @Autowired
    private LlmCallRepository llmCallRepository;

    @Autowired
    private LoginTokenService tokenService;

    @Autowired
    private Clock clock;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        AuthTestFixtures.registerMagicLinkProperties(registry);
        registry.add("app.magic-link.rate.confirm-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-ip-max", () -> "1000");
        registry.add("app.magic-link.rate.issue-address-max", () -> "1000");
        registry.add("app.post.alternate-endings.mock-count", () -> "3");
        registry.add("app.post.alternate-endings.mock-interval", () -> "0ms");
        registry.add("app.post.anthropic.enabled", () -> "false");
        // Low limit to easily trigger exceeded in tests
        registry.add("app.post.llm-budget.monthly-limit-usd", () -> "5.0");
    }

    @BeforeEach
    void clearData() {
        jokeRepository.deleteAll();
        llmCallRepository.deleteAll();
        // Reset clock to June 2026 before each test
        ((MutableClock) clock).setInstant(Instant.parse("2026-06-15T12:00:00Z"));
    }

    private SseTestClient authenticatedClient() throws Exception {
        SseTestClient client = new SseTestClient(port);
        client.loginViaMagicLink(tokenService.issue().token());
        return client;
    }

    private LlmCall callInCurrentMonth(String model, Integer inputTokens, Integer outputTokens) {
        return new LlmCall("gen-budget-test", "writer", "anthropic", model, "v1",
                inputTokens, outputTokens, 100L, "end_turn", null,
                AuthTestFixtures.EMAIL, Instant.parse("2026-06-10T00:00:00Z"));
    }

    private LlmCall callInPreviousMonth(String model, Integer inputTokens, Integer outputTokens) {
        return new LlmCall("gen-budget-prev", "writer", "anthropic", model, "v1",
                inputTokens, outputTokens, 100L, "end_turn", null,
                AuthTestFixtures.EMAIL, Instant.parse("2026-05-25T00:00:00Z"));
    }

    @Test
    void budgetExceededSendsErrorEventAndPreventsGeneration() throws Exception {
        // haiku: 1M input = $0.80 + 1M output = $4.00 = $4.80; then 200k output = $0.80 → total $5.60 ≥ $5
        llmCallRepository.save(callInCurrentMonth("claude-haiku-5-5", 1_000_000, 1_000_000));
        llmCallRepository.save(callInCurrentMonth("claude-haiku-5-5", 0, 200_000));
        Joke joke = jokeRepository.save(new Joke("Zart budzetowy", Instant.now()));

        // T-068: budget guard fires at POST /start, not inside the SSE stream.
        SseTestClient client = authenticatedClient();
        HttpResponse<String> response = client.post(
                "/api/jokes/" + joke.getId() + "/alternate-endings/start", "{}");

        assertThat(response.statusCode())
                .as("budget exceeded must reject POST /start with 503")
                .isEqualTo(503);
        assertThat(response.headers().firstValue("Content-Type").orElse(""))
                .as("budget exceeded must return ProblemDetail media type")
                .contains("problem+json");
        assertThat((String) JsonPath.read(response.body(), "$.detail"))
                .contains("limit");
    }

    @Test
    void previousMonthCallsDoNotCountTowardsCurrentBudget() throws Exception {
        // Large cost but in May — must not count against June budget
        llmCallRepository.save(callInPreviousMonth("claude-haiku-5-5", 100_000_000, 100_000_000));
        Joke joke = jokeRepository.save(new Joke("Zart poprzedni miesiac", Instant.now()));

        SseTestClient client = authenticatedClient();
        String generationId = client.startGeneration(joke.getId());
        int proposalCount = 0;
        try (SseStream stream = client.openStream(joke.getId(), generationId)) {
            assertThat(stream.statusCode).isEqualTo(200);
            SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(5))) != null) {
                assertThat(event.name())
                        .as("previous-month rows must not trigger budget exceeded")
                        .isIn("proposal", "stage", "done");
                if ("proposal".equals(event.name())) {
                    proposalCount++;
                }
            }
        }

        assertThat(proposalCount).isGreaterThan(0);
    }

    @Test
    void generationStartsNormallyWhenBudgetNotExceeded() throws Exception {
        // No LLM calls saved → $0 cost → well within $5 limit
        Joke joke = jokeRepository.save(new Joke("Zart w budzecie", Instant.now()));

        SseTestClient client = authenticatedClient();
        String generationId = client.startGeneration(joke.getId());
        int proposalCount = 0;
        try (SseStream stream = client.openStream(joke.getId(), generationId)) {
            SseEvent event;
            while ((event = stream.poll(Duration.ofSeconds(5))) != null) {
                assertThat(event.name()).isIn("proposal", "stage", "done");
                if ("proposal".equals(event.name())) {
                    proposalCount++;
                }
            }
        }

        assertThat(proposalCount).isEqualTo(3);
    }
}
