package pl.bankzartow.post;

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
        RoleLlmProperties.class, FilterProperties.class})
public class PostConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "app.post.anthropic", name = "enabled", havingValue = "true")
    LlmPortFactory llmPortFactory(AnthropicProperties properties,
                                  LlmCallTelemetryService llmCallTelemetryService) {
        return new LlmPortFactory(properties, llmCallTelemetryService);
    }

    /**
     * JokeOrchestrator — registered only when explicitly enabled. Declared before the mock so
     * that {@link ConditionalOnMissingBean} on the mock correctly sees it and skips the mock.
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
            LlmPortFactory portFactory) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "app.post.anthropic.enabled=true but ANTHROPIC_API_KEY is not set; "
                            + "provide the secret or set app.post.anthropic.enabled=false");
        }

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
        // Config for a disabled role must still exist — the defaults in application.properties
        // always provide it.
        java.util.Map<String, RoleLlmProperties.RoleConfig> roleConfigs = roleLlmProperties.roles();
        for (String roleName : List.of("writer", "critic", "doctor", "analyzer")) {
            if (!enabledRoles.contains(roleName) && roleConfigs.get(roleName) == null) {
                throw new IllegalStateException(
                        "app.post.anthropic.enabled=true but no role configuration for disabled role '"
                                + roleName + "'; add app.post.roles." + roleName
                                + ".provider, .model, .timeout (or restore the default)");
            }
        }

        PromptLoader promptLoader = new PromptLoader();
        LlmPort writerPort = portFactory.createFor(roleConfigs.get("writer"), apiKey);
        LlmPort criticPort = portFactory.createFor(roleConfigs.get("critic"), apiKey);
        LlmPort doctorPort = portFactory.createFor(roleConfigs.get("doctor"), apiKey);
        LlmPort analyzerPort = portFactory.createFor(roleConfigs.get("analyzer"), apiKey);

        return new JokeOrchestrator(writerPort, criticPort, doctorPort, analyzerPort,
                pipelineProperties.analyzerEnabled(), pipelineProperties.criticEnabled(),
                pipelineProperties.doctorEnabled(), promptLoader);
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
