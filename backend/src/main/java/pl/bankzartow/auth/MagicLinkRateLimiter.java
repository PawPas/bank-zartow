package pl.bankzartow.auth;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import pl.bankzartow.auth.MagicLinkRateLimiterProperties.ClientIpSource;

/**
 * In-memory fixed-window rate limiter for magic-link endpoints (T-024). Three
 * independent counter stores: requests per source IP, requests per normalized
 * address, and confirmations per source IP. Time windows use the injected
 * {@link Clock} — tests advance the clock without sleeping.
 *
 * <p><b>IP source.</b> Configured via {@link ClientIpSource}:
 * <ul>
 *   <li>{@code SOCKET} (default): {@link HttpServletRequest#getRemoteAddr()}.
 *       Correct for direct connections; on Railway behind a load balancer this
 *       returns the LB address, degrading per-IP to a global limit.</li>
 *   <li>{@code X_REAL_IP}: reads the {@code X-Real-IP} header. Railway's public
 *       HTTP edge sets this to the connecting client's IP (documented in Railway
 *       Specs and Limits; confirmed by a Railway employee — not a bot — as
 *       "single source of truth for the connecting IP"). Fail-closed: absent or
 *       malformed header returns 429. {@code X-Forwarded-For} and
 *       {@code Forwarded} are explicitly ignored and never used as a fallback
 *       (they are spoofable). Owner-accepted trade-off (T-024, 2026-12-01);
 *       pre-deployment live preflight gate is T-026.</li>
 * </ul>
 *
 * <p><b>Bounded memory.</b> Expired entries are evicted on every call. If live
 * entries still exceed {@link #MAX_ENTRIES_PER_STORE} after eviction, a new key
 * is refused (treated as over-limit). Known keys are always tracked normally.
 * Capacity is enforced globally via an {@link AtomicInteger} CAS so concurrent
 * insertions of different keys cannot collectively exceed the cap.
 */
public final class MagicLinkRateLimiter {

    /** Hard cap per counter store; prevents unbounded growth under random-key floods. */
    static final int MAX_ENTRIES_PER_STORE = 10_000;

    private final ClientIpSource clientIpSource;

    final FixedWindowStore issueByIp;      // package-private for tests
    final FixedWindowStore issueByAddress; // package-private for tests
    final FixedWindowStore confirmByIp;    // package-private for tests

    MagicLinkRateLimiter(MagicLinkRateLimiterProperties props, Clock clock) {
        this.clientIpSource = props.clientIpSource();
        issueByIp     = new FixedWindowStore(props.issueIpMax(),      props.window(), clock);
        issueByAddress = new FixedWindowStore(props.issueAddressMax(), props.window(), clock);
        confirmByIp   = new FixedWindowStore(props.confirmIpMax(),     props.window(), clock);
    }

    /** Returns {@code true} when the IP is within its per-window issuance limit. */
    public boolean tryAcquireIssueByIp(String ip) {
        return issueByIp.tryAcquire(ip);
    }

    /** Returns {@code true} when the normalized address is within its per-window issuance limit. */
    public boolean tryAcquireIssueByAddress(String normalizedAddress) {
        return issueByAddress.tryAcquire(normalizedAddress);
    }

    /** Returns {@code true} when the IP is within its per-window confirmation limit. */
    public boolean tryAcquireConfirmByIp(String ip) {
        return confirmByIp.tryAcquire(ip);
    }

    /**
     * Resolves the client IP from {@code request} using the configured strategy.
     * Returns empty if the IP is absent, malformed, or a comma-list (fail-closed).
     * In {@code X_REAL_IP} mode never reads XFF/Forwarded.
     */
    Optional<String> resolveClientIp(HttpServletRequest request) {
        String raw = switch (clientIpSource) {
            case SOCKET -> request.getRemoteAddr();
            case X_REAL_IP -> request.getHeader("X-Real-IP");
        };
        return parseCanonicalIp(raw);
    }

    /**
     * Parses a raw IP string to its canonical form without DNS lookup. Rejects
     * null, blank, comma-separated lists (XFF-style), and hostname strings.
     * Accepts IPv4 (strict decimal quads) and IPv6 (hex/colon only).
     */
    static Optional<String> parseCanonicalIp(String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        String s = raw.strip();
        if (s.contains(",")) return Optional.empty();
        // Syntactic guard: must look like IPv4 or IPv6 to avoid DNS lookups
        boolean ipv4Like = s.matches("\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}");
        boolean ipv6Like = s.contains(":") && s.chars().allMatch(c ->
                (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')
                || c == ':' || c == '.' || c == '%' || c == '[' || c == ']');
        if (!ipv4Like && !ipv6Like) return Optional.empty();
        try {
            InetAddress addr = InetAddress.getByName(s);
            return Optional.of(addr.getHostAddress());
        } catch (UnknownHostException e) {
            return Optional.empty();
        }
    }

    /** Resets all counters. Package-private; intended for integration tests. */
    void clearAll() {
        issueByIp.clear();
        issueByAddress.clear();
        confirmByIp.clear();
    }

    /** Fixed-window counter store. Thread-safe; expired windows reset automatically. */
    static final class FixedWindowStore {

        private final int limit;
        private final long windowMillis;
        private final Clock clock;
        private final ConcurrentHashMap<String, long[]> map = new ConcurrentHashMap<>();
        /**
         * Global slot counter. Incremented inside {@code compute} via CAS so that
         * concurrent insertions of different keys — each holding only their own
         * bucket lock — cannot collectively exceed {@link #MAX_ENTRIES_PER_STORE}.
         */
        private final AtomicInteger slots = new AtomicInteger(0);

        FixedWindowStore(int limit, java.time.Duration window, Clock clock) {
            this.limit = limit;
            this.windowMillis = window.toMillis();
            this.clock = clock;
        }

        boolean tryAcquire(String key) {
            long now = clock.instant().toEpochMilli();
            evictExpired(now);
            boolean[] granted = {false};
            map.compute(key, (k, entry) -> {
                if (entry == null) {
                    // CAS loop: atomically reserve a global slot across all keys.
                    // compute() holds only this key's bucket lock; slots CAS is the
                    // global synchronisation point for different-key concurrent inserts.
                    int current;
                    do {
                        current = slots.get();
                        if (current >= MAX_ENTRIES_PER_STORE) {
                            granted[0] = false;
                            return null; // don't insert; null means "leave absent"
                        }
                    } while (!slots.compareAndSet(current, current + 1));
                    granted[0] = 1 <= limit;
                    return new long[]{now, 1};
                }
                if (now >= entry[0] + windowMillis) {
                    // Window expired: return a NEW array so that concurrent eviction
                    // of the old expired reference via remove(key, oldRef) correctly
                    // fails — preventing a spurious double-decrement of slots.
                    granted[0] = 1 <= limit;
                    return new long[]{now, 1};
                }
                entry[1]++;
                granted[0] = entry[1] <= limit;
                return entry;
            });
            return granted[0];
        }

        void clear() {
            map.clear();
            slots.set(0);
        }

        int size() {
            return map.size();
        }

        private void evictExpired(long now) {
            int removed = 0;
            for (Map.Entry<String, long[]> e : map.entrySet()) {
                long[] val = e.getValue();
                if (val != null && now >= val[0] + windowMillis) {
                    // remove(key, val) uses reference (==) equality. If compute renewed
                    // the entry (new array), this remove fails — slot not decremented.
                    if (map.remove(e.getKey(), val)) {
                        removed++;
                    }
                }
            }
            if (removed > 0) slots.addAndGet(-removed);
        }
    }
}
