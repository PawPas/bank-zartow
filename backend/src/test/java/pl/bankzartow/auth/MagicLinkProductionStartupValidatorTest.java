package pl.bankzartow.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Unit coverage for the production startup validator (decision D-ML5, task T-026).
 * Password authentication was removed; the validator guards that magic-link is
 * fully configured before accepting production traffic. These unit tests verify
 * the validator's gate-open/gate-closed branching without booting Spring.
 */
class MagicLinkProductionStartupValidatorTest {

    private static MagicLinkProperties propsWithEmail(String email, String publicUrl) {
        return new MagicLinkProperties(
                Optional.ofNullable(email),
                Optional.ofNullable(publicUrl),
                Duration.ofMinutes(15),
                3);
    }

    private static MagicLinkGate openGate() {
        return new MagicLinkGate(
                propsWithEmail("owner@example.test", "https://bank.example.test"),
                Set.of(MagicLinkCapability.DELIVERY, MagicLinkCapability.LIMITER));
    }

    private static MagicLinkGate closedGate() {
        return new MagicLinkGate(
                propsWithEmail(null, null),
                Set.of());
    }

    @Test
    void validatorPassesWhenGateIsOpen() {
        MagicLinkProductionStartupValidator validator =
                new MagicLinkProductionStartupValidator(openGate());
        // Must not throw
        validator.afterSingletonsInstantiated();
    }

    @Test
    void validatorThrowsWhenGateIsClosed() {
        MagicLinkProductionStartupValidator validator =
                new MagicLinkProductionStartupValidator(closedGate());
        assertThatThrownBy(validator::afterSingletonsInstantiated)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("magic-link configuration is incomplete");
    }

    @Test
    void gateIsOpenOnlyWithAllFourPrerequisites() {
        MagicLinkProperties completeProps =
                propsWithEmail("owner@example.test", "https://bank.example.test");
        MagicLinkProperties emptyProps = propsWithEmail(null, null);

        // No capabilities, no properties → closed
        assertThat(new MagicLinkGate(emptyProps, Set.of()).isOpen()).isFalse();

        // Both capabilities but no email/url → closed
        assertThat(new MagicLinkGate(emptyProps,
                Set.of(MagicLinkCapability.DELIVERY, MagicLinkCapability.LIMITER)).isOpen()).isFalse();

        // Complete properties but no capabilities → closed
        assertThat(new MagicLinkGate(completeProps, Set.of()).isOpen()).isFalse();

        // All four → open
        assertThat(new MagicLinkGate(completeProps,
                Set.of(MagicLinkCapability.DELIVERY, MagicLinkCapability.LIMITER)).isOpen()).isTrue();
    }
}
