package pl.bankzartow.post;

import org.springframework.web.reactive.function.client.WebClient;

/**
 * Creates {@link LlmPort} instances from per-role configuration.
 *
 * <p>Provider dispatch is explicit: add a new case here when a second provider is integrated.
 * An unknown provider value causes an {@link IllegalStateException} at application startup
 * (fail-closed), never at request time.
 *
 * <p>All Anthropic clients share one {@link WebClient} (stateless HTTP connection pool);
 * each role gets its own {@link LlmClient} configured with its own model and timeout.
 *
 * <p>Registered as a Spring bean via {@link PostConfiguration} (not a {@code @Component}
 * directly, to remain visible to {@link org.springframework.boot.test.context.runner.ApplicationContextRunner}
 * when only {@code PostConfiguration} is loaded).
 */
class LlmPortFactory {

    private final AnthropicProperties anthropicProperties;
    private final LlmCallTelemetryService telemetryService;
    private final WebClient anthropicWebClient;

    LlmPortFactory(AnthropicProperties anthropicProperties, LlmCallTelemetryService telemetryService) {
        this.anthropicProperties = anthropicProperties;
        this.telemetryService = telemetryService;
        this.anthropicWebClient = WebClient.builder()
                .baseUrl(anthropicProperties.baseUrl())
                .build();
    }

    LlmPort createFor(RoleLlmProperties.RoleConfig config, String apiKey) {
        return switch (config.provider()) {
            case "anthropic" -> new LlmClient(
                    anthropicWebClient, apiKey, config.model(),
                    anthropicProperties.apiVersion(), config.timeout(), telemetryService);
            // TODO: add case "openai" -> ... when a second provider is integrated
            default -> throw new IllegalStateException(
                    "Unknown LLM provider '" + config.provider() + "'; supported providers: anthropic");
        };
    }
}
