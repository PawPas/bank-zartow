package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import reactor.test.StepVerifier;

/**
 * Verifies the default wiring: the mock is the default generator and the service
 * bean is built from the configured generator and limits. Beans are invoked
 * directly (no Spring context needed), which is enough to document the default.
 */
class PostConfigurationTest {

    private static final AlternateEndingsProperties PROPERTIES =
            new AlternateEndingsProperties(5, 280, Duration.ofSeconds(10), 3, Duration.ofMillis(150),
                    Duration.ofSeconds(10));
    private static final AlternateEndingsRequest REQUEST =
            new AlternateEndingsRequest("Wprowadzenie", "Oryginalna puenta");

    private final PostConfiguration configuration = new PostConfiguration();
    private final PromptLoader promptLoader = new PromptLoader();

    @Test
    void defaultGeneratorIsMock() {
        AlternateEndingsGenerator generator =
                configuration.mockAlternateEndingsGenerator(PROPERTIES);

        assertThat(generator).isInstanceOf(MockAlternateEndingsGenerator.class);
    }

    private static final PipelineProperties ALL_ENABLED = new PipelineProperties(true, true, true);

    private static final LlmPricingProperties FULL_PRICING = new LlmPricingProperties(
            java.util.Map.of(
                    "claude-haiku-5-5", new LlmPricingProperties.ModelPrice(0.8, 4.0),
                    "claude-opus-5-5", new LlmPricingProperties.ModelPrice(15.0, 75.0)));

    @Test
    void anthropicEnabledWithNullKeyThrowsIllegalStateException() {
        AnthropicProperties anthropicProps = new AnthropicProperties(
                true, "claude-haiku-5-5", "claude-opus-5-5", "https://api.anthropic.com", "2023-06-01");
        assertThatThrownBy(() -> configuration.jokeOrchestrator(anthropicProps, ALL_ENABLED, null, null, FULL_PRICING))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ANTHROPIC_API_KEY");
    }

    @Test
    void anthropicEnabledWithBlankKeyThrowsIllegalStateException() {
        AnthropicProperties anthropicProps = new AnthropicProperties(
                true, "claude-haiku-5-5", "claude-opus-5-5", "https://api.anthropic.com", "2023-06-01");
        assertThatThrownBy(() -> configuration.jokeOrchestrator(anthropicProps, ALL_ENABLED, "   ", null, FULL_PRICING))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anthropicEnabledWithValidKeyRegistersJokeOrchestrator() {
        AnthropicProperties anthropicProps = new AnthropicProperties(
                true, "claude-haiku-5-5", "claude-opus-5-5", "https://api.anthropic.com", "2023-06-01");
        LlmCallTelemetryService mockTelemetry = org.mockito.Mockito.mock(LlmCallTelemetryService.class);
        AlternateEndingsGenerator result = configuration.jokeOrchestrator(
                anthropicProps, ALL_ENABLED, "test-api-key", mockTelemetry, FULL_PRICING);
        assertThat(result).isInstanceOf(JokeOrchestrator.class);
    }

    @Test
    void anthropicEnabledWithMissingPricingThrowsIllegalStateException() {
        AnthropicProperties anthropicProps = new AnthropicProperties(
                true, "claude-haiku-5-5", "claude-opus-5-5", "https://api.anthropic.com", "2023-06-01");
        LlmCallTelemetryService mockTelemetry = org.mockito.Mockito.mock(LlmCallTelemetryService.class);
        LlmPricingProperties emptyPricing = new LlmPricingProperties(java.util.Map.of());
        assertThatThrownBy(() -> configuration.jokeOrchestrator(
                anthropicProps, ALL_ENABLED, "test-key", mockTelemetry, emptyPricing))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("claude-haiku-5-5");
    }

    @Test
    void anthropicEnabledWithPartialPricingThrowsIllegalStateException() {
        AnthropicProperties anthropicProps = new AnthropicProperties(
                true, "claude-haiku-5-5", "claude-opus-5-5", "https://api.anthropic.com", "2023-06-01");
        LlmCallTelemetryService mockTelemetry = org.mockito.Mockito.mock(LlmCallTelemetryService.class);
        // Only haiku pricing, missing opus pricing
        LlmPricingProperties partialPricing = new LlmPricingProperties(
                java.util.Map.of("claude-haiku-5-5", new LlmPricingProperties.ModelPrice(0.8, 4.0)));
        assertThatThrownBy(() -> configuration.jokeOrchestrator(
                anthropicProps, ALL_ENABLED, "test-key", mockTelemetry, partialPricing))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("claude-opus-5-5");
    }

    // ---- Spring wiring via ApplicationContextRunner (F2) ----

    @Test
    void springContextDefaultsToMockWhenAnthropicDisabled() {
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
                .withPropertyValues("app.post.anthropic.enabled=false")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(AlternateEndingsGenerator.class);
                    assertThat(ctx.getBean(AlternateEndingsGenerator.class))
                            .isInstanceOf(MockAlternateEndingsGenerator.class);
                });
    }

    @Test
    void springContextRegistersExactlyOneJokeOrchestratorWhenEnabledWithKey() {
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
                .withBean(LlmCallTelemetryService.class,
                        () -> org.mockito.Mockito.mock(LlmCallTelemetryService.class))
                .withPropertyValues(
                        "app.post.anthropic.enabled=true",
                        "app.post.anthropic.base-url=http://localhost:0",
                        "ANTHROPIC_API_KEY=test-wiring-key",
                        "app.post.llm-pricing.prices.claude-haiku-5-5.input-per-million-usd=0.8",
                        "app.post.llm-pricing.prices.claude-haiku-5-5.output-per-million-usd=4.0",
                        "app.post.llm-pricing.prices.claude-opus-5-5.input-per-million-usd=15.0",
                        "app.post.llm-pricing.prices.claude-opus-5-5.output-per-million-usd=75.0")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(AlternateEndingsGenerator.class);
                    assertThat(ctx.getBean(AlternateEndingsGenerator.class))
                            .isInstanceOf(JokeOrchestrator.class);
                });
    }

    @Test
    void springContextFailsWhenAnthropicEnabledAndPricingMissingForModel() {
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
                .withBean(LlmCallTelemetryService.class,
                        () -> org.mockito.Mockito.mock(LlmCallTelemetryService.class))
                .withPropertyValues(
                        "app.post.anthropic.enabled=true",
                        "app.post.anthropic.base-url=http://localhost:0",
                        "ANTHROPIC_API_KEY=test-wiring-key")
                        // no llm-pricing configured → both models lack prices
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    Throwable root = ctx.getStartupFailure();
                    while (root.getCause() != null) root = root.getCause();
                    assertThat(root)
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("llm-pricing");
                });
    }

    @Test
    void springContextFailsWhenAnthropicEnabledAndKeyEmpty() {
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
                .withBean(LlmCallTelemetryService.class,
                        () -> org.mockito.Mockito.mock(LlmCallTelemetryService.class))
                .withPropertyValues(
                        "app.post.anthropic.enabled=true",
                        "ANTHROPIC_API_KEY=")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    Throwable root = ctx.getStartupFailure();
                    while (root.getCause() != null) root = root.getCause();
                    assertThat(root)
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("ANTHROPIC_API_KEY");
                });
    }

    @Test
    void springContextFailsWhenAnthropicEnabledAndKeyWhitespace() {
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
                .withBean(LlmCallTelemetryService.class,
                        () -> org.mockito.Mockito.mock(LlmCallTelemetryService.class))
                .withPropertyValues(
                        "app.post.anthropic.enabled=true",
                        "ANTHROPIC_API_KEY=   ")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    Throwable root = ctx.getStartupFailure();
                    while (root.getCause() != null) root = root.getCause();
                    assertThat(root).isInstanceOf(IllegalStateException.class);
                });
    }

    @Test
    void springContextFailsWhenAnthropicEnabledAndKeyAbsent() {
        assumeTrue(System.getenv("ANTHROPIC_API_KEY") == null
                        && System.getProperty("ANTHROPIC_API_KEY") == null,
                "ANTHROPIC_API_KEY is set in environment — skipping absent-key test");
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
                .withBean(LlmCallTelemetryService.class,
                        () -> org.mockito.Mockito.mock(LlmCallTelemetryService.class))
                .withPropertyValues(
                        "app.post.anthropic.enabled=true",
                        "app.post.anthropic.base-url=http://localhost:0")
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    Throwable root = ctx.getStartupFailure();
                    while (root.getCause() != null) root = root.getCause();
                    assertThat(root)
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("ANTHROPIC_API_KEY");
                });
    }

    @Test
    void writerModelDefaultsToOpus55AndModelDefaultsToHaiku55() {
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
                .run(ctx -> {
                    AnthropicProperties props = ctx.getBean(AnthropicProperties.class);
                    assertThat(props.writerModel()).isEqualTo("claude-opus-5-5");
                    assertThat(props.model()).isEqualTo("claude-haiku-5-5");
                });
    }

    @Test
    void alternateEndingsTimeoutDefaultsTo225s() {
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
                .run(ctx -> {
                    AlternateEndingsProperties props = ctx.getBean(AlternateEndingsProperties.class);
                    assertThat(props.timeout()).isEqualTo(java.time.Duration.ofSeconds(225));
                });
    }

    @Test
    void serviceBuiltOnDefaultMockProducesProposals() {
        AlternateEndingsGenerator generator =
                configuration.mockAlternateEndingsGenerator(PROPERTIES);
        AlternateEndingsService service =
                configuration.alternateEndingsService(generator, PROPERTIES);

        StepVerifier.withVirtualTime(() -> service.generate(REQUEST))
                .expectNextCount(2)  // stage writer, stage critic (synchronous, before any delay)
                .thenAwait(Duration.ofMillis(150).multipliedBy(3))
                .expectNextCount(3)  // 3 proposals
                .verifyComplete();
    }
}
