package com.kinetic.invitation.service;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class InvitationRateLimiterTest {

    private static class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void advanceSeconds(long seconds) {
            current.updateAndGet(t -> t.plusSeconds(seconds));
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }

    @Test
    void enforcesMaxRequestsPerWindowAndRefillsAfterExpiry() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-04T12:00:00Z"));
        InvitationRateLimiter limiter = new InvitationRateLimiter(10, 60, 100, clock);

        for (int i = 0; i < 10; i++) {
            assertThat(limiter.tryAcquire("198.51.100.10")).isTrue();
        }
        assertThat(limiter.tryAcquire("198.51.100.10")).isFalse();

        clock.advanceSeconds(61);
        assertThat(limiter.tryAcquire("198.51.100.10")).isTrue();
    }

    @Test
    void blankOrNullIpStillSubjectToRateLimit() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-04T12:00:00Z"));
        InvitationRateLimiter limiter = new InvitationRateLimiter(2, 60, 100, clock);

        assertThat(limiter.tryAcquire(null)).isTrue();
        assertThat(limiter.tryAcquire("   ")).isTrue();
        assertThat(limiter.tryAcquire("")).isFalse();
    }

    @Test
    void boundsTrackedKeyCountAndEvictsStaleBuckets() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-04T12:00:00Z"));
        InvitationRateLimiter limiter = new InvitationRateLimiter(5, 60, 50, clock);

        for (int i = 0; i < 200; i++) {
            assertThat(limiter.tryAcquire("203.0.113." + i)).isTrue();
        }
        assertThat(limiter.trackedKeyCount()).isLessThanOrEqualTo(50);

        clock.advanceSeconds(61);
        assertThat(limiter.tryAcquire("192.0.2.1")).isTrue();
        assertThat(limiter.trackedKeyCount()).isEqualTo(1);
    }
}
