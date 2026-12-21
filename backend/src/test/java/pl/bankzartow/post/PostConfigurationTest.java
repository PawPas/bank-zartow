package pl.bankzartow.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.Map;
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
            new AlternateEndingsProperties(5, 280, Duration.ofSeconds(10), Duration.ofSeconds(15),
                    3, Duration.ofMillis(150), Duration.ofSeconds(10));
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

    private static final PipelineProperties ALL_ENABLED = new PipelineProperties(true, true, true, "classic", 1, 2, false, 10, 48);

    private static final WritersRoomProperties EMPTY_WRITERS_ROOM =
            new WritersRoomProperties(java.util.List.of(), 0, 1, null);

    private static final LlmPricingProperties FULL_PRICING = new LlmPricingProperties(
            Map.of(
                    "claude-haiku-5-5", new LlmPricingProperties.ModelPrice(0.8, 4.0),
                    "claude-opus-5-5", new LlmPricingProperties.ModelPrice(15.0, 75.0)));

    private static final RoleLlmProperties DEFAULT_ROLE_PROPS = new RoleLlmProperties(
            Map.of(
                    "writer", new RoleLlmProperties.RoleConfig("anthropic", "claude-opus-5-5", Duration.ofSeconds(60)),
                    "critic", new RoleLlmProperties.RoleConfig("anthropic", "claude-haiku-5-5", Duration.ofSeconds(45)),
                    "doctor", new RoleLlmProperties.RoleConfig("anthropic", "claude-haiku-5-5", Duration.ofSeconds(45)),
                    "analyzer", new RoleLlmProperties.RoleConfig("anthropic", "claude-haiku-5-5", Duration.ofSeconds(15))));

    private static AnthropicProperties anthropicProps() {
        return new AnthropicProperties(true, "https://api.anthropic.com", "2023-06-01");
    }

    private static LlmPortFactory mockFactory() {
        LlmPortFactory factory = mock(LlmPortFactory.class);
        LlmPort mockPort = mock(LlmPort.class);
        when(mockPort.modelName()).thenReturn("test-model");
        when(factory.createFor(any(), any())).thenReturn(mockPort);
        return factory;
    }

    @Test
    void anthropicEnabledWithNullKeyThrowsIllegalStateException() {
        assertThatThrownBy(() -> configuration.jokeOrchestrator(
                anthropicProps(), DEFAULT_ROLE_PROPS, ALL_ENABLED, null, null, FULL_PRICING,
                mock(LlmPortFactory.class), EMPTY_WRITERS_ROOM, null, null, null, PROPERTIES))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ANTHROPIC_API_KEY");
    }

    @Test
    void anthropicEnabledWithBlankKeyThrowsIllegalStateException() {
        assertThatThrownBy(() -> configuration.jokeOrchestrator(
                anthropicProps(), DEFAULT_ROLE_PROPS, ALL_ENABLED, "   ", null, FULL_PRICING,
                mock(LlmPortFactory.class), EMPTY_WRITERS_ROOM, null, null, null, PROPERTIES))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anthropicEnabledWithValidKeyRegistersJokeOrchestrator() {
        LlmCallTelemetryService mockTelemetry = mock(LlmCallTelemetryService.class);
        AlternateEndingsGenerator result = configuration.jokeOrchestrator(
                anthropicProps(), DEFAULT_ROLE_PROPS, ALL_ENABLED, "test-api-key",
                mockTelemetry, FULL_PRICING, mockFactory(),
                EMPTY_WRITERS_ROOM, null, null, null, PROPERTIES);
        assertThat(result).isInstanceOf(JokeOrchestrator.class);
    }

    @Test
    void anthropicEnabledWithMissingPricingThrowsIllegalStateException() {
        LlmCallTelemetryService mockTelemetry = mock(LlmCallTelemetryService.class);
        LlmPricingProperties emptyPricing = new LlmPricingProperties(Map.of());
        assertThatThrownBy(() -> configuration.jokeOrchestrator(
                anthropicProps(), DEFAULT_ROLE_PROPS, ALL_ENABLED, "test-key",
                mockTelemetry, emptyPricing, mock(LlmPortFactory.class),
                EMPTY_WRITERS_ROOM, null, null, null, PROPERTIES))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("claude-opus-5-5");
    }

    @Test
    void anthropicEnabledWithPartialPricingThrowsIllegalStateException() {
        LlmCallTelemetryService mockTelemetry = mock(LlmCallTelemetryService.class);
        // Only haiku pricing, missing opus pricing (writer role uses opus)
        LlmPricingProperties partialPricing = new LlmPricingProperties(
                Map.of("claude-haiku-5-5", new LlmPricingProperties.ModelPrice(0.8, 4.0)));
        assertThatThrownBy(() -> configuration.jokeOrchestrator(
                anthropicProps(), DEFAULT_ROLE_PROPS, ALL_ENABLED, "test-key",
                mockTelemetry, partialPricing, mock(LlmPortFactory.class),
                EMPTY_WRITERS_ROOM, null, null, null, PROPERTIES))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("claude-opus-5-5");
    }

    @Test
    void unknownPipelineModeThrowsIllegalStateException() {
        LlmCallTelemetryService mockTelemetry = mock(LlmCallTelemetryService.class);
        PipelineProperties unknownMode = new PipelineProperties(true, true, true, "turbo", 1, 2, false, 10, 48);
        assertThatThrownBy(() -> configuration.jokeOrchestrator(
                anthropicProps(), DEFAULT_ROLE_PROPS, unknownMode, "test-api-key",
                mockTelemetry, FULL_PRICING, mockFactory(),
                EMPTY_WRITERS_ROOM, null, null, null, PROPERTIES))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("turbo");
    }

    // ---- Spring wiring via ApplicationContextRunner ----

    private static final String[] DEFAULT_ROLE_PROPERTY_VALUES = {
            "app.post.roles.writer.provider=anthropic",
            "app.post.roles.writer.model=claude-opus-5-5",
            "app.post.roles.writer.timeout=60s",
            "app.post.roles.critic.provider=anthropic",
            "app.post.roles.critic.model=claude-haiku-5-5",
            "app.post.roles.critic.timeout=45s",
            "app.post.roles.doctor.provider=anthropic",
            "app.post.roles.doctor.model=claude-haiku-5-5",
            "app.post.roles.doctor.timeout=45s",
            "app.post.roles.analyzer.provider=anthropic",
            "app.post.roles.analyzer.model=claude-haiku-5-5",
            "app.post.roles.analyzer.timeout=15s",
    };

    private static final String[] FULL_PRICING_PROPERTY_VALUES = {
            "app.post.llm-pricing.prices.claude-haiku-5-5.input-per-million-usd=0.8",
            "app.post.llm-pricing.prices.claude-haiku-5-5.output-per-million-usd=4.0",
            "app.post.llm-pricing.prices.claude-opus-5-5.input-per-million-usd=15.0",
            "app.post.llm-pricing.prices.claude-opus-5-5.output-per-million-usd=75.0",
    };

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
                        () -> mock(LlmCallTelemetryService.class))
                .withPropertyValues("app.post.anthropic.enabled=true",
                        "app.post.anthropic.base-url=http://localhost:0",
                        "ANTHROPIC_API_KEY=test-wiring-key")
                .withPropertyValues(DEFAULT_ROLE_PROPERTY_VALUES)
                .withPropertyValues(FULL_PRICING_PROPERTY_VALUES)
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
                        () -> mock(LlmCallTelemetryService.class))
                .withPropertyValues("app.post.anthropic.enabled=true",
                        "app.post.anthropic.base-url=http://localhost:0",
                        "ANTHROPIC_API_KEY=test-wiring-key")
                .withPropertyValues(DEFAULT_ROLE_PROPERTY_VALUES)
                // no llm-pricing configured → writer model (opus) lacks a price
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
                        () -> mock(LlmCallTelemetryService.class))
                .withPropertyValues("app.post.anthropic.enabled=true",
                        "ANTHROPIC_API_KEY=")
                .withPropertyValues(DEFAULT_ROLE_PROPERTY_VALUES)
                .withPropertyValues(FULL_PRICING_PROPERTY_VALUES)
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
                        () -> mock(LlmCallTelemetryService.class))
                .withPropertyValues("app.post.anthropic.enabled=true",
                        "ANTHROPIC_API_KEY=   ")
                .withPropertyValues(DEFAULT_ROLE_PROPERTY_VALUES)
                .withPropertyValues(FULL_PRICING_PROPERTY_VALUES)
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
                        () -> mock(LlmCallTelemetryService.class))
                .withPropertyValues("app.post.anthropic.enabled=true",
                        "app.post.anthropic.base-url=http://localhost:0")
                .withPropertyValues(DEFAULT_ROLE_PROPERTY_VALUES)
                .withPropertyValues(FULL_PRICING_PROPERTY_VALUES)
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
    void springContextFailsWhenEnabledRoleHasUnknownProvider() {
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
                .withBean(LlmCallTelemetryService.class,
                        () -> mock(LlmCallTelemetryService.class))
                .withPropertyValues("app.post.anthropic.enabled=true",
                        "app.post.anthropic.base-url=http://localhost:0",
                        "ANTHROPIC_API_KEY=test-wiring-key",
                        "app.post.roles.writer.provider=unknown-provider",
                        "app.post.roles.writer.model=claude-opus-5-5",
                        "app.post.roles.writer.timeout=60s")
                .withPropertyValues(
                        "app.post.roles.critic.provider=anthropic",
                        "app.post.roles.critic.model=claude-haiku-5-5",
                        "app.post.roles.critic.timeout=45s",
                        "app.post.roles.doctor.provider=anthropic",
                        "app.post.roles.doctor.model=claude-haiku-5-5",
                        "app.post.roles.doctor.timeout=45s",
                        "app.post.roles.analyzer.provider=anthropic",
                        "app.post.roles.analyzer.model=claude-haiku-5-5",
                        "app.post.roles.analyzer.timeout=15s")
                .withPropertyValues(FULL_PRICING_PROPERTY_VALUES)
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    Throwable root = ctx.getStartupFailure();
                    while (root.getCause() != null) root = root.getCause();
                    assertThat(root)
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("unknown-provider");
                });
    }

    @Test
    void springContextFailsWhenEnabledRoleConfigMissing() {
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
                .withBean(LlmCallTelemetryService.class,
                        () -> mock(LlmCallTelemetryService.class))
                .withPropertyValues("app.post.anthropic.enabled=true",
                        "app.post.anthropic.base-url=http://localhost:0",
                        "ANTHROPIC_API_KEY=test-wiring-key")
                // no role configs at all → writer (always enabled) has no config
                .withPropertyValues(FULL_PRICING_PROPERTY_VALUES)
                .run(ctx -> {
                    assertThat(ctx).hasFailed();
                    Throwable root = ctx.getStartupFailure();
                    while (root.getCause() != null) root = root.getCause();
                    assertThat(root)
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("writer");
                });
    }

    @Test
    void alternateEndingsTimeoutDefaultsTo225s() {
        new ApplicationContextRunner()
                .withUserConfiguration(PostConfiguration.class)
                .run(ctx -> {
                    AlternateEndingsProperties props = ctx.getBean(AlternateEndingsProperties.class);
                    assertThat(props.timeout()).isEqualTo(Duration.ofSeconds(225));
                });
    }

    // ---- ranker config in wide mode ----

    private static WritersRoomProperties minimalWritersRoomProps() {
        return new WritersRoomProperties(
                java.util.List.of(new WritersRoomProperties.WriterConfig(
                        WriterRole.ComedyMechanism.ABSURD, "anthropic", "claude-opus-5-5", Duration.ofSeconds(60), 2)),
                1, 1, Duration.ofSeconds(120));
    }

    private static RoleLlmProperties rankerEnabledRoles() {
        return new RoleLlmProperties(Map.of(
                "critic", new RoleLlmProperties.RoleConfig("anthropic", "claude-haiku-5-5", Duration.ofSeconds(45)),
                "doctor", new RoleLlmProperties.RoleConfig("anthropic", "claude-haiku-5-5", Duration.ofSeconds(45)),
                "analyzer", new RoleLlmProperties.RoleConfig("anthropic", "claude-haiku-5-5", Duration.ofSeconds(15)),
                "ranker", new RoleLlmProperties.RoleConfig("anthropic", "claude-opus-5-5", Duration.ofSeconds(60))));
    }

    private static RoleLlmProperties rankerMissingRoles() {
        return new RoleLlmProperties(Map.of(
                "critic", new RoleLlmProperties.RoleConfig("anthropic", "claude-haiku-5-5", Duration.ofSeconds(45)),
                "doctor", new RoleLlmProperties.RoleConfig("anthropic", "claude-haiku-5-5", Duration.ofSeconds(45)),
                "analyzer", new RoleLlmProperties.RoleConfig("anthropic", "claude-haiku-5-5", Duration.ofSeconds(15))));
    }

    @Test
    void wideMode_rankerEnabled_missingRoleConfigBlocksStart() {
        // wide mode + rankerEnabled=true + no "ranker" role config → fail-closed
        PipelineProperties wideRankerEnabled = new PipelineProperties(
                false, true, false, "wide", 1, 2, true, 10, 48);

        assertThatThrownBy(() -> configuration.jokeOrchestrator(
                anthropicProps(), rankerMissingRoles(), wideRankerEnabled, "test-key",
                mock(LlmCallTelemetryService.class), FULL_PRICING,
                mockFactory(), minimalWritersRoomProps(),
                mock(GenerationCandidateRepository.class),
                mock(DeterministicCandidateFilter.class),
                mock(GenerationCandidateService.class), PROPERTIES))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ranker");
    }

    @Test
    void wideMode_rankerEnabled_missingPricingBlocksStart() {
        // wide mode + rankerEnabled=true + ranker model (opus) has no pricing → fail-closed
        PipelineProperties wideRankerEnabled = new PipelineProperties(
                false, true, false, "wide", 1, 2, true, 10, 48);
        // Pricing has haiku but NOT opus (ranker uses opus)
        LlmPricingProperties haikuOnlyPricing = new LlmPricingProperties(
                Map.of("claude-haiku-5-5", new LlmPricingProperties.ModelPrice(0.8, 4.0)));

        assertThatThrownBy(() -> configuration.jokeOrchestrator(
                anthropicProps(), rankerEnabledRoles(), wideRankerEnabled, "test-key",
                mock(LlmCallTelemetryService.class), haikuOnlyPricing,
                mockFactory(), minimalWritersRoomProps(),
                mock(GenerationCandidateRepository.class),
                mock(DeterministicCandidateFilter.class),
                mock(GenerationCandidateService.class), PROPERTIES))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("claude-opus-5-5");
    }

    @Test
    void wideMode_rankerDisabled_missingRoleConfigDoesNotBlockStart() {
        // wide mode + rankerEnabled=false + no "ranker" role config → OK (disabled role not validated)
        PipelineProperties wideRankerDisabled = new PipelineProperties(
                false, true, false, "wide", 1, 2, false, 10, 48);
        LlmPricingProperties haikuOnlyPricing = new LlmPricingProperties(
                Map.of("claude-haiku-5-5", new LlmPricingProperties.ModelPrice(0.8, 4.0)));

        // Should not throw IllegalStateException about ranker
        // (may still succeed or fail on other grounds — just must not fail on ranker config)
        try {
            configuration.jokeOrchestrator(
                    anthropicProps(), rankerMissingRoles(), wideRankerDisabled, "test-key",
                    mock(LlmCallTelemetryService.class), haikuOnlyPricing,
                    mockFactory(), minimalWritersRoomProps(),
                    mock(GenerationCandidateRepository.class),
                    mock(DeterministicCandidateFilter.class),
                    mock(GenerationCandidateService.class), PROPERTIES);
        } catch (IllegalStateException e) {
            assertThat(e.getMessage()).doesNotContain("ranker");
        }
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
