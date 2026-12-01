package pl.bankzartow.auth;

import java.time.Duration;

/**
 * Configuration for the magic-link rate limiter (T-024). All values are
 * optional; defaults are reversible proposals (D-ML4). Bound via
 * {@link MagicLinkRateLimiterConfig} from:
 * {@code APP_MAGIC_LINK_RATE_ISSUE_IP_MAX},
 * {@code APP_MAGIC_LINK_RATE_ISSUE_ADDRESS_MAX},
 * {@code APP_MAGIC_LINK_RATE_CONFIRM_IP_MAX},
 * {@code APP_MAGIC_LINK_RATE_WINDOW_MINUTES},
 * {@code APP_MAGIC_LINK_RATE_CLIENT_IP_SOURCE}.
 */
public record MagicLinkRateLimiterProperties(
        int issueIpMax,
        int issueAddressMax,
        int confirmIpMax,
        Duration window,
        ClientIpSource clientIpSource) {

    /** How the limiter resolves the client IP from an incoming HTTP request. */
    public enum ClientIpSource {
        /** Use {@code HttpServletRequest.getRemoteAddr()} — correct for direct connections. */
        SOCKET,
        /**
         * Use the {@code X-Real-IP} header set by Railway's public HTTP edge, which
         * the platform sets to the connecting client IP (documented in Railway Specs &amp;
         * Limits; confirmed by Railway employee: "single source of truth for the
         * connecting IP" through the public edge). Fail-closed: absent or malformed
         * header → 429; XFF/Forwarded are explicitly ignored and never used as a
         * fallback. Owner-accepted trade-off (T-024, 2026-12-01); pre-deployment
         * live preflight gate is T-026.
         */
        X_REAL_IP
    }

    static final int DEFAULT_ISSUE_IP_MAX = 5;
    static final int DEFAULT_ISSUE_ADDRESS_MAX = 3;
    static final int DEFAULT_CONFIRM_IP_MAX = 10;
    static final long DEFAULT_WINDOW_MINUTES = 15;
    static final ClientIpSource DEFAULT_CLIENT_IP_SOURCE = ClientIpSource.SOCKET;

    public MagicLinkRateLimiterProperties {
        if (issueIpMax <= 0 || issueAddressMax <= 0 || confirmIpMax <= 0)
            throw new IllegalArgumentException("all rate-limit maxima must be positive");
        if (window == null || window.isZero() || window.isNegative())
            throw new IllegalArgumentException("rate-limit window must be positive");
        if (clientIpSource == null)
            throw new IllegalArgumentException("clientIpSource must not be null");
    }

    /** Backward-compatible overload defaulting to {@code SOCKET} mode. */
    static MagicLinkRateLimiterProperties from(Integer issueIpMax, Integer issueAddressMax,
            Integer confirmIpMax, Long windowMinutes) {
        return from(issueIpMax, issueAddressMax, confirmIpMax, windowMinutes, null);
    }

    static MagicLinkRateLimiterProperties from(Integer issueIpMax, Integer issueAddressMax,
            Integer confirmIpMax, Long windowMinutes, String clientIpSourceName) {
        ClientIpSource source = clientIpSourceName == null
                ? DEFAULT_CLIENT_IP_SOURCE
                : ClientIpSource.valueOf(clientIpSourceName.toUpperCase().replace('-', '_'));
        return new MagicLinkRateLimiterProperties(
                issueIpMax == null ? DEFAULT_ISSUE_IP_MAX : issueIpMax,
                issueAddressMax == null ? DEFAULT_ISSUE_ADDRESS_MAX : issueAddressMax,
                confirmIpMax == null ? DEFAULT_CONFIRM_IP_MAX : confirmIpMax,
                Duration.ofMinutes(windowMinutes == null ? DEFAULT_WINDOW_MINUTES : windowMinutes),
                source);
    }
}
