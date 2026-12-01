package pl.bankzartow.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Developer-only magic-link wiring (task T-021), active exclusively under the
 * {@code dev} profile ({@code SPRING_PROFILES_ACTIVE=dev}). Registers the
 * in-memory {@link MockMagicLinkMailer} and explicitly declares the
 * {@link MagicLinkCapability#DELIVERY} capability, as the epic design mandates
 * for test/dev configurations ({@code docs/EPIC-MAGIC-LINK.md} §8) — so a
 * developer with {@code APP_AUTH_EMAIL} and {@code APP_PUBLIC_URL} set locally
 * can exercise the flow end to end through {@link MagicLinkDevPreviewController}.
 *
 * <p>The {@link MagicLinkCapability#LIMITER} capability is no longer declared
 * here; since T-024 it is contributed by the production
 * {@link MagicLinkRateLimiterConfig} in every context (dev included), so the
 * in-dev declaration became redundant.
 *
 * <p>The default (production) configuration never activates this class, so no
 * mock mailer bean exists there: the gate stays closed until the real adapter
 * (T-025) contributes {@link MagicLinkCapability#DELIVERY} (invariant I8,
 * guard-tested).
 */
@Configuration
@Profile("dev & !prod")
public class MagicLinkDevConfig {

    @Bean
    MockMagicLinkMailer mockMagicLinkMailer() {
        return new MockMagicLinkMailer();
    }

    /** The mock stands in for real delivery — dev only, never production. */
    @Bean
    MagicLinkCapability devDeliveryCapability() {
        return MagicLinkCapability.DELIVERY;
    }
}
