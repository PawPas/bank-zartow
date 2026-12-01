package pl.bankzartow.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.bankzartow.MutableClock;

class MagicLinkRateLimiterTest {

    private static final Instant BASE = Instant.parse("2026-01-01T00:00:00Z");
    private MutableClock clock;
    private MagicLinkRateLimiterProperties props;
    private MagicLinkRateLimiter limiter;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(BASE);
        // 2 IP-issue, 1 address-issue, 3 IP-confirm, 1-minute window
        props = MagicLinkRateLimiterProperties.from(2, 1, 3, 1L);
        limiter = new MagicLinkRateLimiter(props, clock);
    }

    @Test
    void issueByIpAllowsRequestsWithinLimit() {
        assertThat(limiter.tryAcquireIssueByIp("1.2.3.4")).isTrue();
        assertThat(limiter.tryAcquireIssueByIp("1.2.3.4")).isTrue();
        assertThat(limiter.tryAcquireIssueByIp("1.2.3.4")).isFalse();
    }

    @Test
    void issueByAddressAllowsRequestsWithinLimit() {
        assertThat(limiter.tryAcquireIssueByAddress("user@example.com")).isTrue();
        assertThat(limiter.tryAcquireIssueByAddress("user@example.com")).isFalse();
    }

    @Test
    void confirmByIpAllowsRequestsWithinLimit() {
        assertThat(limiter.tryAcquireConfirmByIp("5.6.7.8")).isTrue();
        assertThat(limiter.tryAcquireConfirmByIp("5.6.7.8")).isTrue();
        assertThat(limiter.tryAcquireConfirmByIp("5.6.7.8")).isTrue();
        assertThat(limiter.tryAcquireConfirmByIp("5.6.7.8")).isFalse();
    }

    @Test
    void windowExpiryResetsIssueByIpCounter() {
        limiter.tryAcquireIssueByIp("1.2.3.4");
        limiter.tryAcquireIssueByIp("1.2.3.4");
        assertThat(limiter.tryAcquireIssueByIp("1.2.3.4")).isFalse();
        clock.advance(Duration.ofMinutes(1).plusSeconds(1));
        assertThat(limiter.tryAcquireIssueByIp("1.2.3.4")).isTrue();
    }

    @Test
    void differentKeysHaveIndependentCounters() {
        limiter.tryAcquireIssueByIp("1.2.3.4");
        limiter.tryAcquireIssueByIp("1.2.3.4");
        assertThat(limiter.tryAcquireIssueByIp("1.2.3.4")).isFalse();
        assertThat(limiter.tryAcquireIssueByIp("5.6.7.8"))
                .as("a different IP has its own independent counter")
                .isTrue();
    }

    @Test
    void threeStoresAreIndependentOfEachOther() {
        // exhaust issue-by-ip
        limiter.tryAcquireIssueByIp("x");
        limiter.tryAcquireIssueByIp("x");
        assertThat(limiter.tryAcquireIssueByIp("x")).isFalse();
        // issue-by-address and confirm-by-ip are unaffected
        assertThat(limiter.tryAcquireIssueByAddress("x")).isTrue();
        assertThat(limiter.tryAcquireConfirmByIp("x")).isTrue();
    }

    @Test
    void clearAllResetsAllStores() {
        limiter.tryAcquireIssueByIp("1.2.3.4");
        limiter.tryAcquireIssueByIp("1.2.3.4");
        limiter.tryAcquireIssueByAddress("user@example.com");
        assertThat(limiter.tryAcquireIssueByIp("1.2.3.4")).isFalse();
        assertThat(limiter.tryAcquireIssueByAddress("user@example.com")).isFalse();
        limiter.clearAll();
        assertThat(limiter.tryAcquireIssueByIp("1.2.3.4")).isTrue();
        assertThat(limiter.tryAcquireIssueByAddress("user@example.com")).isTrue();
    }

    @Test
    void boundedMemoryRejectsNewKeysAtCapacity() {
        MagicLinkRateLimiter.FixedWindowStore store =
                new MagicLinkRateLimiter.FixedWindowStore(100, Duration.ofMinutes(1), clock);
        for (int i = 0; i < MagicLinkRateLimiter.MAX_ENTRIES_PER_STORE; i++) {
            store.tryAcquire("key-" + i);
        }
        assertThat(store.size()).isEqualTo(MagicLinkRateLimiter.MAX_ENTRIES_PER_STORE);
        // A new unknown key beyond the cap is rejected (treated as over-limit)
        assertThat(store.tryAcquire("brand-new"))
                .as("new key beyond MAX_ENTRIES_PER_STORE is treated as over-limit to bound memory")
                .isFalse();
        // A known key (already tracked) is still counted normally (key-0 has count 1, limit is 100)
        assertThat(store.tryAcquire("key-0")).isTrue();
    }

    @Test
    void expiredEntriesAreEvictedOnNextAccess() {
        for (int i = 0; i < 50; i++) {
            limiter.tryAcquireIssueByIp("ip-" + i);
        }
        assertThat(limiter.issueByIp.size()).isEqualTo(50);
        clock.advance(Duration.ofMinutes(1).plusSeconds(1));
        // Any access triggers eviction of expired entries
        limiter.tryAcquireIssueByIp("trigger");
        assertThat(limiter.issueByIp.size())
                .as("all 50 expired entries evicted, only the new 'trigger' entry remains")
                .isEqualTo(1);
    }

    @Test
    void propertiesFromNullsUsesDefaults() {
        MagicLinkRateLimiterProperties defaults = MagicLinkRateLimiterProperties.from(null, null, null, null);
        assertThat(defaults.issueIpMax()).isEqualTo(MagicLinkRateLimiterProperties.DEFAULT_ISSUE_IP_MAX);
        assertThat(defaults.issueAddressMax()).isEqualTo(MagicLinkRateLimiterProperties.DEFAULT_ISSUE_ADDRESS_MAX);
        assertThat(defaults.confirmIpMax()).isEqualTo(MagicLinkRateLimiterProperties.DEFAULT_CONFIRM_IP_MAX);
        assertThat(defaults.window())
                .isEqualTo(java.time.Duration.ofMinutes(MagicLinkRateLimiterProperties.DEFAULT_WINDOW_MINUTES));
    }

    @Test
    void propertiesRejectsNonPositiveValues() {
        assertThatThrownBy(() -> MagicLinkRateLimiterProperties.from(0, 1, 1, 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MagicLinkRateLimiterProperties.from(1, 1, 1, 0L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void windowBoundaryIsInclusiveForReset() {
        // Fill to limit (issueIpMax = 2)
        limiter.tryAcquireIssueByIp("1.2.3.4");
        limiter.tryAcquireIssueByIp("1.2.3.4");
        assertThat(limiter.tryAcquireIssueByIp("1.2.3.4")).isFalse();

        // Advance to exactly the window boundary: now == windowStart + windowMillis
        clock.advance(Duration.ofMinutes(1));
        assertThat(limiter.tryAcquireIssueByIp("1.2.3.4"))
                .as("at exact boundary (now == windowStart + windowMillis) a new window opens")
                .isTrue();
        // Second call within new window still allowed
        assertThat(limiter.tryAcquireIssueByIp("1.2.3.4")).isTrue();
        // Third call in new window is over limit
        assertThat(limiter.tryAcquireIssueByIp("1.2.3.4")).isFalse();
    }

    @Test
    void concurrentCallsToSameKeyGrantExactlyLimitPermits() throws Exception {
        int limit = 5;
        MagicLinkRateLimiterProperties concurrProps = MagicLinkRateLimiterProperties.from(limit, 1, 3, 1L);
        MagicLinkRateLimiter concurrLimiter = new MagicLinkRateLimiter(concurrProps, clock);
        int threads = limit * 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        AtomicInteger granted = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    if (concurrLimiter.tryAcquireIssueByIp("1.2.3.4")) {
                        granted.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        done.await();
        pool.shutdown();
        assertThat(granted.get())
                .as("exactly %d permits granted concurrently — no double-grant, no under-grant", limit)
                .isEqualTo(limit);
    }

    @Test
    void concurrentNewKeyFloodAtCapacityAdmitsExactlyOneAtCapMinus1() throws Exception {
        // Pre-fill to MAX-1: exactly one slot free
        MagicLinkRateLimiter.FixedWindowStore store =
                new MagicLinkRateLimiter.FixedWindowStore(100, Duration.ofMinutes(1), clock);
        for (int i = 0; i < MagicLinkRateLimiter.MAX_ENTRIES_PER_STORE - 1; i++) {
            store.tryAcquire("existing-" + i);
        }
        assertThat(store.size()).isEqualTo(MagicLinkRateLimiter.MAX_ENTRIES_PER_STORE - 1);

        // Two threads race to fill the last slot — exactly 1 must win
        int racingThreads = 2;
        ExecutorService pool = Executors.newFixedThreadPool(racingThreads);
        AtomicInteger admitted = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(racingThreads);
        for (int i = 0; i < racingThreads; i++) {
            int idx = i;
            pool.submit(() -> {
                try {
                    start.await();
                    if (store.tryAcquire("race-new-" + idx)) admitted.incrementAndGet();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        done.await();
        pool.shutdown();
        assertThat(admitted.get())
                .as("exactly 1 new key admitted when at MAX-1 (CAS prevents double-slot)")
                .isEqualTo(1);
        assertThat(store.size())
                .as("final map size is exactly MAX_ENTRIES_PER_STORE")
                .isEqualTo(MagicLinkRateLimiter.MAX_ENTRIES_PER_STORE);
    }

    @Test
    void floodAtCapacityDoesNotEvictExhaustedKnownKey() throws Exception {
        // Use limit=1 so key-0 becomes exhausted after one call
        MagicLinkRateLimiter.FixedWindowStore store =
                new MagicLinkRateLimiter.FixedWindowStore(1, Duration.ofMinutes(1), clock);
        // Fill MAX-1 slots with other keys, then fill the last slot with key-0
        for (int i = 1; i < MagicLinkRateLimiter.MAX_ENTRIES_PER_STORE; i++) {
            store.tryAcquire("existing-" + i);
        }
        store.tryAcquire("key-0"); // count=1=limit; next call returns false
        assertThat(store.size()).isEqualTo(MagicLinkRateLimiter.MAX_ENTRIES_PER_STORE);
        assertThat(store.tryAcquire("key-0")).isFalse(); // exhausted (count=2>limit=1)

        // Flood with new keys — all should be rejected (map is at capacity)
        int floodThreads = 50;
        ExecutorService pool = Executors.newFixedThreadPool(floodThreads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(floodThreads);
        for (int i = 0; i < floodThreads; i++) {
            int idx = i;
            pool.submit(() -> {
                try {
                    start.await();
                    store.tryAcquire("flood-" + idx);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        done.await();
        pool.shutdown();

        // key-0 is still tracked (not evicted by flood) and still at its limit
        assertThat(store.tryAcquire("key-0"))
                .as("exhausted known key is not evicted by flood of rejected new keys")
                .isFalse();
    }

    @Test
    void parseCanonicalIpAcceptsValidIpv4() {
        assertThat(MagicLinkRateLimiter.parseCanonicalIp("192.168.1.1")).contains("192.168.1.1");
        assertThat(MagicLinkRateLimiter.parseCanonicalIp("127.0.0.1")).contains("127.0.0.1");
        assertThat(MagicLinkRateLimiter.parseCanonicalIp("  10.0.0.1  ")).contains("10.0.0.1");
    }

    @Test
    void parseCanonicalIpAcceptsValidIpv6() {
        // IPv6 loopback
        assertThat(MagicLinkRateLimiter.parseCanonicalIp("::1")).isPresent();
        // Full IPv6
        assertThat(MagicLinkRateLimiter.parseCanonicalIp("2001:db8::1")).isPresent();
    }

    @Test
    void parseCanonicalIpRejectsCommaList() {
        assertThat(MagicLinkRateLimiter.parseCanonicalIp("1.2.3.4,5.6.7.8")).isEmpty();
        assertThat(MagicLinkRateLimiter.parseCanonicalIp("1.2.3.4, 5.6.7.8")).isEmpty();
    }

    @Test
    void parseCanonicalIpRejectsHostname() {
        assertThat(MagicLinkRateLimiter.parseCanonicalIp("evil.com")).isEmpty();
        assertThat(MagicLinkRateLimiter.parseCanonicalIp("localhost")).isEmpty();
    }

    @Test
    void parseCanonicalIpRejectsNullAndBlank() {
        assertThat(MagicLinkRateLimiter.parseCanonicalIp(null)).isEmpty();
        assertThat(MagicLinkRateLimiter.parseCanonicalIp("")).isEmpty();
        assertThat(MagicLinkRateLimiter.parseCanonicalIp("   ")).isEmpty();
    }

    @Test
    void propertiesDefaultClientIpSourceIsSocket() {
        MagicLinkRateLimiterProperties defaults = MagicLinkRateLimiterProperties.from(null, null, null, null);
        assertThat(defaults.clientIpSource())
                .isEqualTo(MagicLinkRateLimiterProperties.DEFAULT_CLIENT_IP_SOURCE)
                .isEqualTo(MagicLinkRateLimiterProperties.ClientIpSource.SOCKET);
    }
}
