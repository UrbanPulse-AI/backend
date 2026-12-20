package com.urbanpulse.ratelimit;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.time.Duration;
import java.util.function.LongSupplier;

/**
 * In-memory token buckets, one per (endpoint group, client). Idle buckets are
 * dropped after 10 minutes and the map is capped, so many distinct clients
 * cannot exhaust memory. Per instance: with N instances a client gets up to N
 * times the limit, so it is used for tests, the demo, and as the fallback when
 * Redis is down (see {@link RedisRateLimiter}).
 */
public class LocalRateLimiter implements RateLimiter {

    private final Cache<String, TokenBucket> buckets = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(10))
            .maximumSize(100_000)
            .build();
    private final LongSupplier nanoClock;

    public LocalRateLimiter(LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
    }

    @Override
    public long tryAcquire(String key, int perMinute) {
        long now = nanoClock.getAsLong();
        long waitNanos = buckets.get(key + "|" + perMinute, k -> new TokenBucket(perMinute, now)).tryTake(now);
        return waitNanos == 0 ? 0 : Math.max(1, (long) Math.ceil(waitNanos / 1e9));
    }
}
