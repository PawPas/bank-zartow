package pl.bankzartow.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Public endpoint requesting a magic link (task T-021): {@code POST
 * /api/auth/magic-link}. Active only while {@link MagicLinkGate} is open —
 * otherwise it answers {@code 404} as if it did not exist, and the rest of the
 * application is untouched. CSRF protection applies like to every other
 * state-changing request (double-submit cookie).
 *
 * <p>The gate is consulted before validation, so a closed gate answers {@code 404}
 * even to a semantically invalid address; only a transport-level JSON parse error
 * can yield {@code 400} ahead of the gate. With the gate open, a syntactically
 * invalid request is the only {@code 400}; a rate-limited IP gets {@code 429};
 * every other processed request — allowed or foreign address, send failure, full
 * pool, over-address-limit — returns the identical empty {@code 202} (invariant
 * I6).
 *
 * <p>The per-IP limit (T-024) uses the address returned by
 * {@link HttpServletRequest#getRemoteAddr()} — see {@link MagicLinkRateLimiter}
 * for the Railway/shared-IP caveat.
 */
@RestController
class MagicLinkRequestController {

    /**
     * Request body. The compact constructor trims the address so format
     * validation tolerates surrounding whitespace; full normalization (trim +
     * lower case) happens in {@link MagicLinkRequestService}.
     */
    record MagicLinkRequest(@NotBlank @Email String email) {
        MagicLinkRequest {
            email = email == null ? null : email.trim();
        }

        @Override
        public String toString() {
            return "MagicLinkRequest[REDACTED]";
        }
    }

    private final MagicLinkGate gate;
    private final MagicLinkRequestService service;
    private final Validator validator;
    private final MagicLinkRateLimiter rateLimiter;

    MagicLinkRequestController(MagicLinkGate gate, MagicLinkRequestService service,
            Validator validator, MagicLinkRateLimiter rateLimiter) {
        this.gate = gate;
        this.service = service;
        this.validator = validator;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/api/auth/magic-link")
    ResponseEntity<Void> request(@RequestBody MagicLinkRequest body,
            HttpServletRequest servletRequest) {
        if (!gate.isOpen()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        // Validated programmatically (not via @Valid) so the closed gate above
        // wins over format validation and answers 404 first. The detail stays
        // generic and never echoes the submitted address.
        if (!validator.validate(body).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid request content.");
        }
        // Per-IP rate limit (T-024). Fail-closed: if IP cannot be resolved (e.g.
        // absent X-Real-IP in Railway mode) the request is rejected with 429.
        Optional<String> clientIp = rateLimiter.resolveClientIp(servletRequest);
        if (clientIp.isEmpty() || !rateLimiter.tryAcquireIssueByIp(clientIp.get())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        }
        service.requestMagicLink(body.email());
        return ResponseEntity.accepted().build();
    }
}
