package pl.bankzartow.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import pl.bankzartow.auth.MagicLinkMailer.SendOutcome;

/**
 * Unit tests for {@link ResendMagicLinkMailer} (task T-025). All Resend API calls
 * are stubbed via {@link MockRestServiceServer} — no real HTTP is made.
 * Tests cover: success, permanent 4xx failure, 429 retry (single), idempotency
 * key stability, 5xx/timeout uncertainty, log redaction (I5).
 */
@ExtendWith(OutputCaptureExtension.class)
class ResendMagicLinkMailerTest {

    private static final String API_URL = "https://api.resend.com/emails";
    private static final String API_KEY = "re_unit_test_key_placeholder";
    private static final String SENDER = "onboarding@resend.dev";
    // Values chosen to be recognizable in assertions; must NOT appear in logs (I5).
    private static final String RECIPIENT = "owner-secret@example.test";
    private static final String LINK =
            "https://app.example.test/login/confirm#token=secret_token_abc123";
    private static final String SUCCESS_BODY =
            "{\"id\":\"123e4567-e89b-12d3-a456-426614174000\"}";

    private MockRestServiceServer server;
    private ResendMagicLinkMailer mailer;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        mailer = new ResendMagicLinkMailer(builder.build(), API_KEY, SENDER);
    }

    @Test
    void successfulResponseIsSent() {
        server.expect(requestTo(API_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(SUCCESS_BODY, MediaType.APPLICATION_JSON));

        assertThat(mailer.send(RECIPIENT, LINK)).isEqualTo(SendOutcome.SENT);
        server.verify();
    }

    @Test
    void unauthorizedIsDefiniteFailure() {
        server.expect(requestTo(API_URL))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThat(mailer.send(RECIPIENT, LINK)).isEqualTo(SendOutcome.DEFINITE_FAILURE);
        server.verify();
    }

    @Test
    void forbiddenIsDefiniteFailure() {
        // 403 covers resend.dev test-domain restriction and other auth rejections.
        server.expect(requestTo(API_URL))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThat(mailer.send(RECIPIENT, LINK)).isEqualTo(SendOutcome.DEFINITE_FAILURE);
        server.verify();
    }

    @Test
    void rateLimitedThenSuccessOnRetryIsSent() {
        server.expect(requestTo(API_URL))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo(API_URL))
                .andRespond(withSuccess(SUCCESS_BODY, MediaType.APPLICATION_JSON));

        assertThat(mailer.send(RECIPIENT, LINK)).isEqualTo(SendOutcome.SENT);
        server.verify();
    }

    @Test
    void rateLimitedOnBothAttemptsIsDefiniteFailure() {
        server.expect(requestTo(API_URL))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo(API_URL))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertThat(mailer.send(RECIPIENT, LINK)).isEqualTo(SendOutcome.DEFINITE_FAILURE);
        server.verify();
    }

    @Test
    void serverErrorIsUncertainWithNoRetry() {
        // Only one expectation: MockRestServiceServer fails if a second request is made.
        server.expect(requestTo(API_URL))
                .andRespond(withServerError());

        assertThat(mailer.send(RECIPIENT, LINK)).isEqualTo(SendOutcome.UNCERTAIN);
        server.verify();
    }

    @Test
    void timeoutIsUncertain() throws IOException {
        server.expect(requestTo(API_URL))
                .andRespond(withException(new SocketTimeoutException("simulated read timeout")));

        assertThat(mailer.send(RECIPIENT, LINK)).isEqualTo(SendOutcome.UNCERTAIN);
        server.verify();
    }

    @Test
    void ambiguousRetryResultIsUncertain() {
        // 429 (definite, retry allowed) → 500 (uncertain on retry) → overall uncertain.
        server.expect(requestTo(API_URL))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo(API_URL))
                .andRespond(withServerError());

        assertThat(mailer.send(RECIPIENT, LINK)).isEqualTo(SendOutcome.UNCERTAIN);
        server.verify();
    }

    @Test
    void sameIdempotencyKeyUsedForInitialAttemptAndRetry() {
        List<String> capturedKeys = new ArrayList<>();

        server.expect(requestTo(API_URL))
                .andExpect(r -> capturedKeys.add(r.getHeaders().getFirst("Idempotency-Key")))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo(API_URL))
                .andExpect(r -> capturedKeys.add(r.getHeaders().getFirst("Idempotency-Key")))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        mailer.send(RECIPIENT, LINK);

        server.verify();
        assertThat(capturedKeys).hasSize(2);
        assertThat(capturedKeys.get(0))
                .as("retry must carry the same idempotency key as the first attempt")
                .isNotNull()
                .isEqualTo(capturedKeys.get(1));
    }

    @Test
    void recipientNotInLogs(CapturedOutput output) {
        server.expect(requestTo(API_URL))
                .andRespond(withSuccess(SUCCESS_BODY, MediaType.APPLICATION_JSON));

        mailer.send(RECIPIENT, LINK);

        assertThat(output.getAll())
                .as("recipient must not appear in any log line (invariant I5)")
                .doesNotContain(RECIPIENT);
    }

    @Test
    void linkAndTokenNotInLogs(CapturedOutput output) {
        server.expect(requestTo(API_URL))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        mailer.send(RECIPIENT, LINK);

        assertThat(output.getAll())
                .as("confirm link must not appear in any log line (invariant I5)")
                .doesNotContain(LINK);
        assertThat(output.getAll())
                .as("token value from link fragment must not appear in logs (invariant I5)")
                .doesNotContain("secret_token_abc123");
    }

    @Test
    void apiKeyNotInLogs(CapturedOutput output) {
        server.expect(requestTo(API_URL))
                .andRespond(withSuccess(SUCCESS_BODY, MediaType.APPLICATION_JSON));

        mailer.send(RECIPIENT, LINK);

        assertThat(output.getAll())
                .as("API key must not appear in any log line (invariant I5)")
                .doesNotContain(API_KEY);
    }

    @Test
    void noMoreThanTwoRequestsMadeTotal() {
        // 429 → retry → 429: exactly 2 requests total, no further retry.
        server.expect(requestTo(API_URL))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo(API_URL))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        mailer.send(RECIPIENT, LINK);

        // server.verify() confirms all expectations were consumed (no missing, no extra).
        server.verify();
    }
}
