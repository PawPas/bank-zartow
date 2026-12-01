package pl.bankzartow.auth;

import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory fixed-window rate limiter for magic-link endpoints (T-024). Three
 * independent counter stores: requests per source IP, requests per normalized
 * address, and confirmations per source IP. Time windows use the injected
 * {@link Clock} — tests advance the clock without sleeping.
 *
 * <p><b>IP address caveat.</b> Source IP comes from
 * {@link jakarta.servlet.http.HttpServletRequest#getRemoteAddr()}.
 * On Railway (single-instance PaaS behind a load balancer) this is the
 * load-balancer address, not the actual client address — the per-IP limit
 * degrades to a global rate limit. Reading {@code X-Forwarded-For} without a
 * verified trusted-proxy contract would let any client spoof the header and
 * bypass the limit entirely, so it is deliberately not used. Honest tradeoff:
 * shared-IP protection is limited; password login remains a fully independent
 * path unaffected by magic-link limits (T-024 scope).
 *
 * <p><b>Bounded memory.</b> Expired entries are evicted on every call. If
 * live entries still exceed {@link #MAX_ENTRIES_PER_STORE} after eviction
 * (mass-random-IP or mass-random-address attack), a new key is refused (treated
 * as over-limit) rather than letting the map grow without bound. Known keys are
 * still tracked normally.
 */
public final class MagicLinkRateLimiter {

    /** Hard cap per counter store; prevents unbounded growth under random-key floods. */
    static final int MAX_ENTRIES_PER_STORE = 10_000;

    final FixedWindowStore issueByIp;      // package-private for tests
    final FixedWindowStore issueByAddress; // package-private for tests
    final FixedWindowStore confirmByIp;    // package-private for tests

    MagicLinkRateLimiter(MagicLinkRateLimiterProperties props, Clock clock) {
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

        FixedWindowStore(int limit, java.time.Duration window, Clock clock) {
            this.limit = limit;
            this.windowMillis = window.toMillis();
            this.clock = clock;
        }

        boolean tryAcquire(String key) {
            long now = clock.instant().toEpochMilli();
            evictExpired(now);
            // The granted decision is captured inside the compute lambda so it
            // reflects the exact counter state atomically assigned to this call,
            // without reading the shared mutable array after compute returns.
            // The capacity check also runs inside compute: returning null prevents
            // inserting a new entry. map.size() is not exclusive w.r.t. concurrent
            // inserts of *other* keys (compute only locks this key's bucket), so the
            // cap may be exceeded by at most O(concurrent threads) during a mass
            // new-key flood — a bounded overshoot, not unbounded growth.
            boolean[] granted = {false};
            map.compute(key, (k, entry) -> {
                if (entry == null) {
                    if (map.size() >= MAX_ENTRIES_PER_STORE) {
                        granted[0] = false;
                        return null; // don't insert; null means "leave absent"
                    }
                    granted[0] = 1 <= limit;
                    return new long[]{now, 1};
                }
                if (now >= entry[0] + windowMillis) {
                    entry[0] = now;
                    entry[1] = 1;
                } else {
                    entry[1]++;
                }
                granted[0] = entry[1] <= limit;
                return entry;
            });
            return granted[0];
        }

        void clear() {
            map.clear();
        }

        int size() {
            return map.size();
        }

        private void evictExpired(long now) {
            map.entrySet().removeIf(e -> now >= e.getValue()[0] + windowMillis);
        }
    }
}
