package pl.bankzartow.auth;

import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Production configuration for the magic-link rate limiter (T-024). Declares
 * the {@link MagicLinkCapability#LIMITER} bean, which is the second of the two
 * capabilities the production {@link MagicLinkGate} requires to open (the first,
 * {@link MagicLinkCapability#DELIVERY}, arrives with the real mail adapter in
 * T-025). Until T-025 is merged the gate stays closed even with this bean
 * present.
 *
 * <p>The capability bean is named {@code magicLinkLimiterCapability} (not
 * {@code limiterCapability}) to avoid a bean-name conflict with any
 * {@code @TestConfiguration} that explicitly declares the same capability under
 * the conventional name. Having two beans of the same type is harmless: Spring
 * collects them into a {@code List<MagicLinkCapability>} and
 * {@code EnumSet.copyOf} deduplicates.
 *
 * <p>The capability bean is conditional on
 * {@code app.magic-link.rate.limiter-capability.enabled} (default: {@code true}).
 * Set to {@code false} in tests that need DELIVERY but not LIMITER to verify the
 * gate stays closed without the limiter capability.
 */
@Configuration
public class MagicLinkRateLimiterConfig {

    @Bean
    MagicLinkRateLimiterProperties magicLinkRateLimiterProperties(Environment env) {
        return MagicLinkRateLimiterProperties.from(
                env.getProperty("app.magic-link.rate.issue-ip-max", Integer.class),
                env.getProperty("app.magic-link.rate.issue-address-max", Integer.class),
                env.getProperty("app.magic-link.rate.confirm-ip-max", Integer.class),
                env.getProperty("app.magic-link.rate.window-minutes", Long.class),
                env.getProperty("app.magic-link.rate.client-ip-source"));
    }

    @Bean
    MagicLinkRateLimiter magicLinkRateLimiter(MagicLinkRateLimiterProperties props, Clock clock) {
        return new MagicLinkRateLimiter(props, clock);
    }

    @Bean
    @ConditionalOnProperty(
            name = "app.magic-link.rate.limiter-capability.enabled",
            havingValue = "true",
            matchIfMissing = true)
    MagicLinkCapability magicLinkLimiterCapability() {
        return MagicLinkCapability.LIMITER;
    }
}
