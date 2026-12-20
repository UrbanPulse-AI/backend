package com.urbanpulse.ratelimit;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.time.Duration;
import java.util.function.LongSupplier;

/**
 * In-memory token buckets, one per (endpoint group, client). Idle buckets are
 * dropped after 10 minutes and the map is capped, so many distinct clients
 * cannot exhaust memory. Per instance: with N instances a client gets up to N
 * times the limit (a shared Redis counter would fix that).
 */
public class RateLimiter {

    private final Cache<String, TokenBucket> buckets = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(10))
            .maximumSize(100_000)
            .build();
    private final LongSupplier nanoClock;

    public RateLimiter(LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
    }

    /** 0 if the request may go ahead, otherwise the seconds to wait (at least 1). */
    public long tryAcquire(String key, int perMinute) {
        long now = nanoClock.getAsLong();
        long waitNanos = buckets.get(key + "|" + perMinute, k -> new TokenBucket(perMinute, now)).tryTake(now);
        return waitNanos == 0 ? 0 : Math.max(1, (long) Math.ceil(waitNanos / 1e9));
    }
}
