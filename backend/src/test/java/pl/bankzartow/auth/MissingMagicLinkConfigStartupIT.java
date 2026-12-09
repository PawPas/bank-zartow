package pl.bankzartow.auth;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import pl.bankzartow.BankZartowApplication;

/**
 * Guards the acceptance criterion "in the {@code prod} profile the application
 * refuses to start unless the full magic-link configuration is present"
 * (decision D-ML5, task T-026). A valid database is provided so Flyway and the
 * schema check pass; the prod validator runs after all beans are ready, so only
 * a missing magic-link variable — not a missing password credential — blocks
 * startup. The {@code prod} Spring profile is activated via the properties so
 * {@link MagicLinkProductionStartupValidator} is registered.
 */
@Testcontainers
class MissingMagicLinkConfigStartupIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String FAKE_RESEND_KEY = "re_test_fake";
    private static final String FAKE_SENDER = "noreply@example.test";

    private SpringApplicationBuilder baseApplication() {
        return new SpringApplicationBuilder(BankZartowApplication.class)
                .properties(
                        "spring.profiles.active=prod",
                        "spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                        "spring.datasource.username=" + POSTGRES.getUsername(),
                        "spring.datasource.password=" + POSTGRES.getPassword(),
                        "app.post.anthropic.enabled=false",
                        "spring.main.web-application-type=none");
    }

    @Test
    void prodStartupFailsWhenEmailIsMissing() {
        // All Resend + publicUrl present, but APP_AUTH_EMAIL absent → gate closed → validator throws.
        assertThatThrownBy(() -> baseApplication()
                .properties(
                        "app.public-url=https://bank.example.test",
                        "app.mail.resend.api-key=" + FAKE_RESEND_KEY,
                        "app.mail.resend.sender=" + FAKE_SENDER)
                .run())
                .hasMessageContaining("magic-link configuration is incomplete");
    }

    @Test
    void prodStartupFailsWhenPublicUrlIsMissing() {
        // All Resend + email present, but APP_PUBLIC_URL absent → gate closed → validator throws.
        assertThatThrownBy(() -> baseApplication()
                .properties(
                        "app.auth.email=owner@example.test",
                        "app.mail.resend.api-key=" + FAKE_RESEND_KEY,
                        "app.mail.resend.sender=" + FAKE_SENDER)
                .run())
                .hasMessageContaining("magic-link configuration is incomplete");
    }

    @Test
    void prodStartupFailsWhenResendApiKeyIsMissing() {
        // Email + publicUrl present, but no Resend API key → no DELIVERY capability → gate closed.
        assertThatThrownBy(() -> baseApplication()
                .properties(
                        "app.auth.email=owner@example.test",
                        "app.public-url=https://bank.example.test",
                        "app.mail.resend.sender=" + FAKE_SENDER)
                .run())
                .hasMessageContaining("magic-link configuration is incomplete");
    }

    @Test
    void prodStartupSucceedsWithCompleteConfiguration() throws Exception {
        // All four required values present → gate opens → validator passes.
        baseApplication()
                .properties(
                        "app.auth.email=owner@example.test",
                        "app.public-url=https://bank.example.test",
                        "app.mail.resend.api-key=" + FAKE_RESEND_KEY,
                        "app.mail.resend.sender=" + FAKE_SENDER)
                .run().close();
    }
}
