package pl.bankzartow.auth;

import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * Shared test constants and helpers for integration tests that need magic-link
 * authentication. Password authentication was removed by decision D-ML5; the only
 * way to authenticate in tests is by issuing a token via {@link LoginTokenService}
 * and confirming it via HTTP (or the HTTP client helpers on the various test clients).
 */
public final class AuthTestFixtures {

    /** The allowed e-mail address used as both the magic-link target and the principal name. */
    public static final String EMAIL = "owner@example.test";

    /** The public base URL registered for tests. */
    public static final String PUBLIC_URL = "https://bank.example.test";

    private AuthTestFixtures() {
    }

    /**
     * Registers the magic-link environment properties so a full application context
     * can start. These are the minimum properties needed for most integration tests
     * that exercise the magic-link gate; tests that also need the gate open must
     * additionally import {@link GateFullPrerequisitesConfiguration} or declare
     * their own capabilities.
     */
    public static void registerMagicLinkProperties(DynamicPropertyRegistry registry) {
        registry.add("app.auth.email", () -> EMAIL);
        registry.add("app.public-url", () -> PUBLIC_URL);
    }
}
