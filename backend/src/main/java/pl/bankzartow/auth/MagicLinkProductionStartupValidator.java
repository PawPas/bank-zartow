package pl.bankzartow.auth;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Fail-closed startup guard for the {@code prod} profile (decision D-ML5).
 * Password authentication was removed; magic link is the only login method.
 * Without a complete magic-link configuration the application must refuse to
 * start in production — otherwise the owner would be locked out with no way
 * to log in.
 *
 * <p>Active only when the {@code prod} Spring profile is set
 * ({@code SPRING_PROFILES_ACTIVE=prod}). Tests and local development do not
 * set this profile, so they are unaffected.
 *
 * <p>The check runs after all singleton beans are instantiated, so
 * {@link MagicLinkGate} reflects the final resolved state of the
 * {@link MagicLinkCapability} beans (DELIVERY from the real Resend adapter and
 * LIMITER from the rate-limiter config).
 */
@Component
@Profile("prod")
class MagicLinkProductionStartupValidator implements SmartInitializingSingleton {

    private final MagicLinkGate gate;

    MagicLinkProductionStartupValidator(MagicLinkGate gate) {
        this.gate = gate;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (!gate.isOpen()) {
            throw new IllegalStateException(
                    "Production startup failed: magic-link configuration is incomplete. "
                            + "Set APP_AUTH_EMAIL, APP_PUBLIC_URL, APP_MAIL_RESEND_API_KEY and "
                            + "APP_MAIL_RESEND_SENDER, then restart.");
        }
    }
}
