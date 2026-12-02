package pl.bankzartow.auth;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/**
 * Real mail adapter for the magic-link feature (task T-025), using the Resend
 * transactional email API ({@code POST https://api.resend.com/emails}).
 *
 * <p>Invariant I5 ({@code docs/EPIC-MAGIC-LINK.md} §5): the recipient, the
 * confirm link (which carries the token in its URL fragment), and the API key
 * are never written to logs, response bodies are never read or logged.
 *
 * <p>Retry policy (epic doc §9, D-ML6): at most one retry, only on 429
 * (rate-limited — the mail definitely was not sent). Any 5xx or IO/timeout
 * result is treated as {@link MagicLinkMailer.SendOutcome#UNCERTAIN} without
 * retry: conservative after any uncertain attempt, because the mail may have
 * reached the provider's queue before the error occurred.
 *
 * <p>Idempotency key: a random UUID prefixed with {@code magic-link-send/},
 * generated once per {@link #send} call and reused for the retry. Never
 * derived from the token (I5). Prevents duplicate delivery when the provider
 * already processed the first attempt.
 */
class ResendMagicLinkMailer implements MagicLinkMailer {

    private static final Logger log = LoggerFactory.getLogger(ResendMagicLinkMailer.class);
    private static final String API_URL = "https://api.resend.com/emails";
    private static final String EMAIL_SUBJECT = "Twój link do logowania do Bank Żartów";

    private final RestClient restClient;
    private final String apiKey;
    private final String senderAddress;

    ResendMagicLinkMailer(RestClient restClient, String apiKey, String senderAddress) {
        this.restClient = restClient;
        this.apiKey = apiKey;
        this.senderAddress = senderAddress;
    }

    @Override
    public SendOutcome send(String recipient, String link) {
        // Key is stable across the one allowed retry; never derived from the token (I5).
        String idempotencyKey = "magic-link-send/" + UUID.randomUUID();
        return attempt(recipient, link, idempotencyKey, 1);
    }

    private SendOutcome attempt(String recipient, String link, String idempotencyKey,
            int attemptNumber) {
        int status;
        try {
            status = restClient.post()
                    .uri(API_URL)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Idempotency-Key", idempotencyKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(buildRequestBody(recipient, link))
                    .exchange((req, res) -> res.getStatusCode().value(), true);
        } catch (Exception e) {
            // IO error or timeout — uncertain; mail may have reached the provider.
            // Exception message is not logged: it may carry the recipient (I5).
            log.warn("Magic-link mail attempt {} raised {}", attemptNumber,
                    e.getClass().getSimpleName());
            return SendOutcome.UNCERTAIN;
        }

        if (status >= 200 && status < 300) {
            log.info("Magic-link mail sent on attempt {}", attemptNumber);
            return SendOutcome.SENT;
        }
        if (status == 429) {
            if (attemptNumber == 1) {
                log.warn("Magic-link mail rate limited on attempt 1, retrying with same idempotency key");
                return attempt(recipient, link, idempotencyKey, 2);
            }
            log.warn("Magic-link mail still rate limited after retry (definite failure)");
            return SendOutcome.DEFINITE_FAILURE;
        }
        if (status >= 400 && status < 500) {
            // Synchronous rejection — mail definitely not sent (I5: no status body logged).
            log.warn("Magic-link mail rejected with 4xx status {} (definite failure)", status);
            return SendOutcome.DEFINITE_FAILURE;
        }
        // 5xx or unexpected: conservative — server may have queued the mail.
        log.warn("Magic-link mail got status {} (uncertain)", status);
        return SendOutcome.UNCERTAIN;
    }

    /**
     * Builds the Resend API request body. The recipient and link are present
     * here (they go into the mail) but are never logged or exposed elsewhere (I5).
     */
    private Map<String, Object> buildRequestBody(String recipient, String link) {
        String textBody = "Kliknij poniższy link, aby zalogować się do Bank Żartów.\n"
                + "Link jest jednorazowy i ważny przez chwilę.\n\n"
                + link
                + "\n\nJeśli to nie Ty wysłałeś to żądanie, zignoruj tę wiadomość.";
        // Link appears in the href — it is intentionally in the mail body (§3, §9).
        String htmlBody = "<p>Kliknij poniższy link, aby zalogować się do Bank Żartów.</p>"
                + "<p>Link jest jednorazowy i ważny przez chwilę.</p>"
                + "<p><a href=\"" + link + "\">Zaloguj się</a></p>"
                + "<p>Jeśli to nie Ty wysłałeś to żądanie, zignoruj tę wiadomość.</p>";

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("from", senderAddress);
        body.put("to", new String[]{recipient});
        body.put("subject", EMAIL_SUBJECT);
        body.put("text", textBody);
        body.put("html", htmlBody);
        return body;
    }
}
