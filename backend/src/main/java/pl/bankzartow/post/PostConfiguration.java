package pl.bankzartow.post;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

/**
 * Wires the alternate-endings core.
 *
 * <p>Provider selection is configuration-driven:
 * <ul>
 *   <li>Default (no config / {@code app.post.anthropic.enabled=false}): the mock generator is
 *       used — no API key and no network access are required. Tests and local development always
 *       land here.</li>
 *   <li>{@code app.post.anthropic.enabled=true}: the Anthropic adapter is registered. The
 *       environment variable {@code ANTHROPIC_API_KEY} must be set; the application refuses to
 *       start without it (fail-closed). The mock is not registered in this case.</li>
 * </ul>
 *
 * <p>No provider is switched automatically at runtime: a failure ends the stream, it never
 * falls back to another source.
 */
@Configuration
@EnableConfigurationProperties({AlternateEndingsProperties.class, AnthropicProperties.class,
        PipelineProperties.class, LlmPricingProperties.class, LlmBudgetProperties.class,
        RoleLlmProperties.class, FilterProperties.class, WritersRoomProperties.class})
public class PostConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "app.post.anthropic", name = "enabled", havingValue = "true")
    LlmPortFactory llmPortFactory(AnthropicProperties properties,
                                  LlmCallTelemetryService llmCallTelemetryService) {
        return new LlmPortFactory(properties, llmCallTelemetryService);
    }

    /**
     * JokeOrchestrator (classic) or WidePipelineOrchestrator (wide) — registered only when
     * explicitly enabled. Declared before the mock so that {@link ConditionalOnMissingBean}
     * on the mock correctly sees it and skips the mock.
     *
     * <p>Mode is controlled by {@code app.post.pipeline.mode} (default: {@code classic}).
     * An unknown value is fail-closed: the application refuses to start.
     *
     * <p>Wide-mode dependencies ({@code candidateRepository}, {@code candidateFilter},
     * {@code candidateService}) are optional ({@code required=false}) so that test contexts
     * that only load {@link PostConfiguration} without JPA/component-scan still work for
     * the classic pipeline.
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.post.anthropic", name = "enabled", havingValue = "true")
    AlternateEndingsGenerator jokeOrchestrator(
            AnthropicProperties properties,
            RoleLlmProperties roleLlmProperties,
            PipelineProperties pipelineProperties,
            @Value("${ANTHROPIC_API_KEY:#{null}}") String apiKey,
            LlmCallTelemetryService llmCallTelemetryService,
            LlmPricingProperties pricingProperties,
            LlmPortFactory portFactory,
            WritersRoomProperties writersRoomProperties,
            @Autowired(required = false) GenerationCandidateRepository candidateRepository,
            @Autowired(required = false) DeterministicCandidateFilter candidateFilter,
            @Autowired(required = false) GenerationCandidateService candidateService,
            AlternateEndingsProperties alternateEndingsProperties) {

        String mode = pipelineProperties.mode();
        if (!"classic".equals(mode) && !"wide".equals(mode)) {
            throw new IllegalStateException(
                    "app.post.pipeline.mode must be 'classic' or 'wide', was: '" + mode + "'");
        }

        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "app.post.anthropic.enabled=true but ANTHROPIC_API_KEY is not set; "
                            + "provide the secret or set app.post.anthropic.enabled=false");
        }

        PromptLoader promptLoader = new PromptLoader();

        if ("classic".equals(mode)) {
            return buildClassicOrchestrator(roleLlmProperties, pipelineProperties,
                    apiKey, pricingProperties, portFactory, promptLoader);
        } else {
            return buildWideOrchestrator(roleLlmProperties, pipelineProperties,
                    apiKey, pricingProperties, portFactory, promptLoader,
                    writersRoomProperties, candidateRepository, candidateFilter,
                    candidateService, alternateEndingsProperties);
        }
    }

    private static AlternateEndingsGenerator buildClassicOrchestrator(
            RoleLlmProperties roleLlmProperties,
            PipelineProperties pipelineProperties,
            String apiKey,
            LlmPricingProperties pricingProperties,
            LlmPortFactory portFactory,
            PromptLoader promptLoader) {

        List<String> enabledRoles = new ArrayList<>();
        enabledRoles.add("writer");
        if (pipelineProperties.criticEnabled()) enabledRoles.add("critic");
        if (pipelineProperties.doctorEnabled()) enabledRoles.add("doctor");
        if (pipelineProperties.analyzerEnabled()) enabledRoles.add("analyzer");

        for (String roleName : enabledRoles) {
            RoleLlmProperties.RoleConfig config = roleLlmProperties.roles().get(roleName);
            if (config == null) {
                throw new IllegalStateException(
                        "app.post.anthropic.enabled=true but no role configuration for '" + roleName
                                + "'; add app.post.roles." + roleName + ".provider, .model, .timeout");
            }
            if (!pricingProperties.prices().containsKey(config.model())) {
                throw new IllegalStateException(
                        "app.post.anthropic.enabled=true but no LLM pricing configured for model '"
                                + config.model() + "'; add app.post.llm-pricing.prices."
                                + config.model() + ".input-per-million-usd and output-per-million-usd");
            }
        }

        // All 4 roles require a port even when a role is disabled (JokeOrchestrator creates
        // the role object regardless; the flag only controls whether it is called).
        java.util.Map<String, RoleLlmProperties.RoleConfig> roleConfigs = roleLlmProperties.roles();
        for (String roleName : List.of("writer", "critic", "doctor", "analyzer")) {
            if (!enabledRoles.contains(roleName) && roleConfigs.get(roleName) == null) {
                throw new IllegalStateException(
                        "app.post.anthropic.enabled=true but no role configuration for disabled role '"
                                + roleName + "'; add app.post.roles." + roleName
                                + ".provider, .model, .timeout (or restore the default)");
            }
        }

        LlmPort writerPort = portFactory.createFor(roleConfigs.get("writer"), apiKey);
        LlmPort criticPort = portFactory.createFor(roleConfigs.get("critic"), apiKey);
        LlmPort doctorPort = portFactory.createFor(roleConfigs.get("doctor"), apiKey);
        LlmPort analyzerPort = portFactory.createFor(roleConfigs.get("analyzer"), apiKey);

        return new JokeOrchestrator(writerPort, criticPort, doctorPort, analyzerPort,
                pipelineProperties.analyzerEnabled(), pipelineProperties.criticEnabled(),
                pipelineProperties.doctorEnabled(), promptLoader);
    }

    private static AlternateEndingsGenerator buildWideOrchestrator(
            RoleLlmProperties roleLlmProperties,
            PipelineProperties pipelineProperties,
            String apiKey,
            LlmPricingProperties pricingProperties,
            LlmPortFactory portFactory,
            PromptLoader promptLoader,
            WritersRoomProperties writersRoomProperties,
            GenerationCandidateRepository candidateRepository,
            DeterministicCandidateFilter candidateFilter,
            GenerationCandidateService candidateService,
            AlternateEndingsProperties alternateEndingsProperties) {

        if (candidateRepository == null || candidateFilter == null || candidateService == null) {
            throw new IllegalStateException(
                    "app.post.pipeline.mode=wide requires JPA context beans "
                            + "(GenerationCandidateRepository, DeterministicCandidateFilter, "
                            + "GenerationCandidateService) — ensure full application context is loaded");
        }

        List<WritersRoomProperties.WriterConfig> writerConfigs =
                writersRoomProperties.writers() != null ? writersRoomProperties.writers() : List.of();
        if (writerConfigs.isEmpty()) {
            throw new IllegalStateException(
                    "app.post.pipeline.mode=wide requires app.post.writers-room.writers to be configured");
        }
        if (writersRoomProperties.stageTimeout() == null) {
            throw new IllegalStateException(
                    "app.post.pipeline.mode=wide requires app.post.writers-room.stage-timeout to be set");
        }

        for (WritersRoomProperties.WriterConfig wc : writerConfigs) {
            if (!pricingProperties.prices().containsKey(wc.model())) {
                throw new IllegalStateException(
                        "app.post.pipeline.mode=wide but no LLM pricing for writers-room model '"
                                + wc.model() + "'");
            }
        }

        List<String> wideRoles = new ArrayList<>();
        wideRoles.add("critic");
        wideRoles.add("doctor");
        if (pipelineProperties.analyzerEnabled()) wideRoles.add("analyzer");
        if (pipelineProperties.rankerEnabled()) wideRoles.add("ranker");

        java.util.Map<String, RoleLlmProperties.RoleConfig> roleConfigs = roleLlmProperties.roles();
        for (String roleName : wideRoles) {
            RoleLlmProperties.RoleConfig config = roleConfigs.get(roleName);
            if (config == null) {
                throw new IllegalStateException(
                        "app.post.pipeline.mode=wide but no role configuration for '"
                                + roleName + "'");
            }
            if (!pricingProperties.prices().containsKey(config.model())) {
                throw new IllegalStateException(
                        "app.post.pipeline.mode=wide but no LLM pricing for role '"
                                + roleName + "' model '" + config.model() + "'");
            }
        }

        // If analyzer is enabled but not in roleConfigs, provide a fallback port
        // using the critic config (analyzer is always present in defaults, but guard anyway).
        RoleLlmProperties.RoleConfig analyzerConfig = roleConfigs.getOrDefault("analyzer",
                roleConfigs.get("critic"));
        LlmPort analyzerPort = portFactory.createFor(analyzerConfig, apiKey);
        LlmPort criticPort = portFactory.createFor(roleConfigs.get("critic"), apiKey);
        LlmPort doctorPort = portFactory.createFor(roleConfigs.get("doctor"), apiKey);
        LlmPort rankerPort = pipelineProperties.rankerEnabled()
                ? portFactory.createFor(roleConfigs.get("ranker"), apiKey)
                : null;

        List<WritersRoomService.AuthorSlot> slots = new ArrayList<>();
        for (WritersRoomProperties.WriterConfig wc : writerConfigs) {
            RoleLlmProperties.RoleConfig writerRoleConfig =
                    new RoleLlmProperties.RoleConfig(wc.provider(), wc.model(), wc.timeout());
            LlmPort port = portFactory.createFor(writerRoleConfig, apiKey);
            slots.add(new WritersRoomService.AuthorSlot(port, wc.mechanism(), wc.count()));
        }

        WritersRoomService writersRoomService = new WritersRoomService(
                slots, promptLoader, candidateService,
                writersRoomProperties.minAuthors(),
                writersRoomProperties.concurrency(),
                writersRoomProperties.stageTimeout());

        return new WidePipelineOrchestrator(
                analyzerPort, writersRoomService,
                candidateRepository, candidateFilter, candidateService,
                criticPort, doctorPort,
                pipelineProperties.analyzerEnabled(),
                pipelineProperties.criticEnabled(),
                pipelineProperties.doctorEnabled(),
                alternateEndingsProperties.maxCount(),
                pipelineProperties.maxPerMechanism(),
                pipelineProperties.maxPerFirstWord(),
                rankerPort,
                pipelineProperties.rankerEnabled(),
                pipelineProperties.rankerTopSize(),
                pipelineProperties.rankerPoolSize(),
                promptLoader);
    }

    @Bean
    @ConditionalOnMissingBean(AlternateEndingsGenerator.class)
    AlternateEndingsGenerator mockAlternateEndingsGenerator(AlternateEndingsProperties properties) {
        return new MockAlternateEndingsGenerator(properties.mockCount(), properties.mockInterval());
    }

    @Bean
    AlternateEndingsService alternateEndingsService(AlternateEndingsGenerator generator,
                                                    AlternateEndingsProperties properties) {
        return new AlternateEndingsService(generator, properties.maxCount(),
                properties.maxLength(), properties.timeout());
    }
}
