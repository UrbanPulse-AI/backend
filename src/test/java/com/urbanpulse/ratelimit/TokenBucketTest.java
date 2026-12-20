package com.urbanpulse.ratelimit;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class TokenBucketTest {

    @Test
    void allowsABurstThenRefillsSteadily() {
        AtomicLong now = new AtomicLong(0);
        RateLimiter limiter = new LocalRateLimiter(now::get);

        for (int i = 0; i < 3; i++) {
            assertThat(limiter.tryAcquire("ip:1.2.3.4", 3)).isZero();
        }
        assertThat(limiter.tryAcquire("ip:1.2.3.4", 3)).isEqualTo(20); // 3 per minute = one every 20 s
        assertThat(limiter.tryAcquire("ip:5.6.7.8", 3)).isZero();        // other clients unaffected

        now.addAndGet(20_000_000_000L);
        assertThat(limiter.tryAcquire("ip:1.2.3.4", 3)).isZero();
        assertThat(limiter.tryAcquire("ip:1.2.3.4", 3)).isPositive();
    }
}
