package pl.bankzartow.auth;

import java.time.Duration;

/**
 * Configuration for the magic-link rate limiter (T-024). All values are
 * optional; defaults are reversible proposals (D-ML4). Bound via
 * {@link MagicLinkRateLimiterConfig} from:
 * {@code APP_MAGIC_LINK_RATE_ISSUE_IP_MAX},
 * {@code APP_MAGIC_LINK_RATE_ISSUE_ADDRESS_MAX},
 * {@code APP_MAGIC_LINK_RATE_CONFIRM_IP_MAX},
 * {@code APP_MAGIC_LINK_RATE_WINDOW_MINUTES}.
 */
public record MagicLinkRateLimiterProperties(
        int issueIpMax,
        int issueAddressMax,
        int confirmIpMax,
        Duration window) {

    static final int DEFAULT_ISSUE_IP_MAX = 5;
    static final int DEFAULT_ISSUE_ADDRESS_MAX = 3;
    static final int DEFAULT_CONFIRM_IP_MAX = 10;
    static final long DEFAULT_WINDOW_MINUTES = 15;

    public MagicLinkRateLimiterProperties {
        if (issueIpMax <= 0 || issueAddressMax <= 0 || confirmIpMax <= 0)
            throw new IllegalArgumentException("all rate-limit maxima must be positive");
        if (window == null || window.isZero() || window.isNegative())
            throw new IllegalArgumentException("rate-limit window must be positive");
    }

    static MagicLinkRateLimiterProperties from(Integer issueIpMax, Integer issueAddressMax,
            Integer confirmIpMax, Long windowMinutes) {
        return new MagicLinkRateLimiterProperties(
                issueIpMax == null ? DEFAULT_ISSUE_IP_MAX : issueIpMax,
                issueAddressMax == null ? DEFAULT_ISSUE_ADDRESS_MAX : issueAddressMax,
                confirmIpMax == null ? DEFAULT_CONFIRM_IP_MAX : confirmIpMax,
                Duration.ofMinutes(windowMinutes == null ? DEFAULT_WINDOW_MINUTES : windowMinutes));
    }
}
