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
 *
 * <p>Note: there is no single {@code max-output-tokens} here any more. The three-role
 * pipeline ({@link WriterRole}, {@link CriticRole}, {@link DoctorRole}) each sizes its
 * own {@code max_tokens} (see their {@code MAX_TOKENS} constants), so a single shared
 * value would be meaningless.
 */
@ConfigurationProperties(prefix = "app.post.anthropic")
public record AnthropicProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("claude-haiku-5-5") String model,
        @DefaultValue("claude-opus-5-5") String writerModel,
        @DefaultValue("https://api.anthropic.com") String baseUrl,
        @DefaultValue("2023-06-01") String apiVersion) {
}
