package pl.bankzartow.post;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Map;

/**
 * Per-role LLM configuration. Binds {@code app.post.roles.<role>.{provider,model,timeout}}.
 *
 * <p>Keys are role names: writer, critic, doctor, analyzer. Defaults are set in
 * {@code application.properties} to reproduce the original two-model setup:
 * writer → opus, rest → haiku.
 *
 * <p>When {@code app.post.anthropic.enabled=true}, every enabled role must have a config
 * entry with a known provider and a priced model; the application refuses to start otherwise
 * (fail-closed). Disabled pipeline roles are exempt from pricing validation.
 */
@ConfigurationProperties(prefix = "app.post")
public record RoleLlmProperties(Map<String, RoleConfig> roles) {

    public RoleLlmProperties {
        roles = (roles == null) ? java.util.Map.of() : java.util.Collections.unmodifiableMap(roles);
    }

    public record RoleConfig(String provider, String model, Duration timeout) {}
}
