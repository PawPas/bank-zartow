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

    @Test
    void anthropicEnabledWithNullKeyThrowsIllegalStateException() {
        AnthropicProperties anthropicProps = new AnthropicProperties(
                true, "claude-haiku-5-5", "claude-opus-5-5", "https://api.anthropic.com", "2023-06-01");
        assertThatThrownBy(() -> configuration.jokeOrchestrator(anthropicProps, ALL_ENABLED, null, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ANTHROPIC_API_KEY");
    }

    @Test
    void anthropicEnabledWithBlankKeyThrowsIllegalStateException() {
        AnthropicProperties anthropicProps = new AnthropicProperties(
                true, "claude-haiku-5-5", "claude-opus-5-5", "https://api.anthropic.com", "2023-06-01");
        assertThatThrownBy(() -> configuration.jokeOrchestrator(anthropicProps, ALL_ENABLED, "   ", null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anthropicEnabledWithValidKeyRegistersJokeOrchestrator() {
        AnthropicProperties anthropicProps = new AnthropicProperties(
                true, "claude-haiku-5-5", "claude-opus-5-5", "https://api.anthropic.com", "2023-06-01");
        LlmCallTelemetryService mockTelemetry = org.mockito.Mockito.mock(LlmCallTelemetryService.class);
        AlternateEndingsGenerator result = configuration.jokeOrchestrator(
                anthropicProps, ALL_ENABLED, "test-api-key", mockTelemetry);
        assertThat(result).isInstanceOf(JokeOrchestrator.class);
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
                        "ANTHROPIC_API_KEY=test-wiring-key")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(AlternateEndingsGenerator.class);
                    assertThat(ctx.getBean(AlternateEndingsGenerator.class))
                            .isInstanceOf(JokeOrchestrator.class);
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
                .thenAwait(Duration.ofMillis(150).multipliedBy(3))
                .expectNextCount(3)
                .verifyComplete();
    }
}
