package pl.bankzartow.post;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration for the Anthropic Messages API adapter.
 *
 * <p>When {@code enabled} is false (the default), the Anthropic adapter is not registered and
 * the mock is used — no key or network access is required. When {@code enabled} is true, the
 * adapter is registered and {@code ANTHROPIC_API_KEY} must be set in the environment; the
 * application refuses to start without it (fail-closed).
 *
 * <p>The secret API key is NOT bound here. It is injected separately from
 * {@code ANTHROPIC_API_KEY} in {@link PostConfiguration} so it never appears in a bound
 * properties record and cannot be inadvertently logged.
 */
@ConfigurationProperties(prefix = "app.post.anthropic")
public record AnthropicProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("claude-haiku-5-5") String model,
        @DefaultValue("https://api.anthropic.com") String baseUrl,
        @DefaultValue("2023-06-01") String apiVersion,
        @DefaultValue("4000") int maxOutputTokens) {

    public AnthropicProperties {
        if (maxOutputTokens <= 0) {
            throw new IllegalArgumentException(
                    "app.post.anthropic.max-output-tokens must be positive, was " + maxOutputTokens);
        }
    }
}
