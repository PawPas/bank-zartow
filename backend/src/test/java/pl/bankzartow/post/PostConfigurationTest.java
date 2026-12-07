package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
            new AlternateEndingsProperties(5, 280, Duration.ofSeconds(10), 3, Duration.ofMillis(150));
    private static final AlternateEndingsRequest REQUEST =
            new AlternateEndingsRequest("Wprowadzenie", "Oryginalna puenta");

    private final PostConfiguration configuration = new PostConfiguration();

    @Test
    void defaultGeneratorIsMock() {
        AlternateEndingsGenerator generator =
                configuration.mockAlternateEndingsGenerator(PROPERTIES);

        assertThat(generator).isInstanceOf(MockAlternateEndingsGenerator.class);
    }

    @Test
    void anthropicEnabledWithNullKeyThrowsIllegalStateException() {
        AnthropicProperties anthropicProps = new AnthropicProperties(
                true, "claude-haiku-5-5", "https://api.anthropic.com", "2023-06-01", 512);
        assertThatThrownBy(() -> configuration.anthropicAlternateEndingsGenerator(
                        anthropicProps, PROPERTIES, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ANTHROPIC_API_KEY");
    }

    @Test
    void anthropicEnabledWithBlankKeyThrowsIllegalStateException() {
        AnthropicProperties anthropicProps = new AnthropicProperties(
                true, "claude-haiku-5-5", "https://api.anthropic.com", "2023-06-01", 512);
        assertThatThrownBy(() -> configuration.anthropicAlternateEndingsGenerator(
                        anthropicProps, PROPERTIES, "   "))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anthropicEnabledWithValidKeyRegistersAnthropicGenerator() {
        AnthropicProperties anthropicProps = new AnthropicProperties(
                true, "claude-haiku-5-5", "https://api.anthropic.com", "2023-06-01", 512);
        AlternateEndingsGenerator result = configuration.anthropicAlternateEndingsGenerator(
                anthropicProps, PROPERTIES, "test-api-key");
        assertThat(result).isInstanceOf(AnthropicAlternateEndingsGenerator.class);
    }

    // ---- Spring wiring via ApplicationContextRunner (F2) ----

    @Test
    void springContextDefaultsToMockWhenAnthropicDisabled() {
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(AlternateEndingsGenerator.class);
                    assertThat(ctx.getBean(AlternateEndingsGenerator.class))
                            .isInstanceOf(MockAlternateEndingsGenerator.class);
                });
    }

    @Test
    void springContextRegistersExactlyOneAnthropicBeanWhenEnabledWithKey() {
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
                .withPropertyValues(
                        "app.post.anthropic.enabled=true",
                        "ANTHROPIC_API_KEY=test-wiring-key")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(AlternateEndingsGenerator.class);
                    assertThat(ctx.getBean(AlternateEndingsGenerator.class))
                            .isInstanceOf(AnthropicAlternateEndingsGenerator.class);
                });
    }

    @Test
    void springContextFailsWhenAnthropicEnabledAndKeyMissing() {
        // Empty key triggers isBlank() check → IllegalStateException at bean creation.
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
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
