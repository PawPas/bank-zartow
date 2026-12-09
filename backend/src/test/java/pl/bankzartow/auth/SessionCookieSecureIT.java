package pl.bankzartow.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pl.bankzartow.TestcontainersConfiguration;

/**
 * Confirms the production hardening: when {@code APP_SESSION_COOKIE_SECURE=true}
 * (as it is on Railway/HTTPS) the session cookie set by magic-link confirmation
 * carries the {@code Secure} flag. The flag is driven by the environment, so this
 * behaviour is switched on by the {@code server.servlet.session.cookie.secure}
 * property registered below.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, GateFullPrerequisitesConfiguration.class})
class SessionCookieSecureIT {

    @LocalServerPort
    private int port;

    @Autowired
    private LoginTokenService tokenService;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("app.auth.email", () -> AuthTestFixtures.EMAIL);
        registry.add("app.public-url", () -> AuthTestFixtures.PUBLIC_URL);
        registry.add("server.servlet.session.cookie.secure", () -> "true");
        // Suppress rate-limit counters so they don't interfere with this single test.
        registry.add("app.magic-link.rate.confirm-ip-max", () -> "1000");
        registry.add("app.post.anthropic.enabled", () -> "false");
    }

    @Test
    void sessionCookieIsSecureWhenEnabledForProduction() throws Exception {
        String token = tokenService.issue().token();
        AuthHttpClient http = new AuthHttpClient(port);
        http.bootstrapSession();

        HttpResponse<String> confirm = http.confirmMagicLink(token);

        String sessionCookie = confirm.headers().allValues("Set-Cookie").stream()
                .filter(value -> value.startsWith("JSESSIONID="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("confirm did not set a session cookie"));
        assertThat(sessionCookie).containsIgnoringCase("Secure");
    }
}
