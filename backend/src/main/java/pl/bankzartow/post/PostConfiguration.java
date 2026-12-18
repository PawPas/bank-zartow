package pl.bankzartow.post;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;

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
        PipelineProperties.class, LlmPricingProperties.class, LlmBudgetProperties.class})
public class PostConfiguration {

    /**
     * JokeOrchestrator — registered only when explicitly enabled. Declared before the mock so
     * that {@link ConditionalOnMissingBean} on the mock correctly sees it and skips the mock.
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.post.anthropic", name = "enabled", havingValue = "true")
    AlternateEndingsGenerator jokeOrchestrator(
            AnthropicProperties properties,
            PipelineProperties pipelineProperties,
            @Value("${ANTHROPIC_API_KEY:#{null}}") String apiKey,
            LlmCallTelemetryService llmCallTelemetryService,
            LlmPricingProperties pricingProperties) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "app.post.anthropic.enabled=true but ANTHROPIC_API_KEY is not set; "
                            + "provide the secret or set app.post.anthropic.enabled=false");
        }
        for (String model : java.util.List.of(properties.model(), properties.writerModel())) {
            if (!pricingProperties.prices().containsKey(model)) {
                throw new IllegalStateException(
                        "app.post.anthropic.enabled=true but no LLM pricing configured for model '"
                                + model + "'; add app.post.llm-pricing.prices."
                                + model + ".input-per-million-usd and output-per-million-usd");
            }
        }
        PromptLoader promptLoader = new PromptLoader();
        WebClient webClient = WebClient.builder()
                .baseUrl(properties.baseUrl())
                .build();
        LlmClient writerClient = new LlmClient(webClient, apiKey, properties.writerModel(),
                properties.apiVersion(), Duration.ofSeconds(60), llmCallTelemetryService);
        LlmClient mainClient = new LlmClient(webClient, apiKey, properties.model(),
                properties.apiVersion(), LlmClient.DEFAULT_PER_CALL_TIMEOUT, llmCallTelemetryService);
        LlmClient analyzerClient = new LlmClient(webClient, apiKey, properties.model(),
                properties.apiVersion(), Duration.ofSeconds(15), llmCallTelemetryService);
        return new JokeOrchestrator(writerClient, mainClient, analyzerClient,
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
