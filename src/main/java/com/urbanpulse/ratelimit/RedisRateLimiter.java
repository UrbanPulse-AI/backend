package com.urbanpulse.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Token buckets kept in Redis, so the limit holds across all backend instances.
 *
 * The whole read-refill-take step runs as one Lua script, which Redis executes
 * atomically: two instances can never both take the last token. The script uses
 * Redis's own clock (TIME), so instances with skewed clocks still agree.
 *
 * If Redis is down, it falls back to {@link LocalRateLimiter} (limits per
 * instance) and logs a warning: requests are neither failed nor left unlimited.
 */
public class RedisRateLimiter implements RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);
    private static final Duration WARN_EVERY = Duration.ofMinutes(1);

    /** Returns the milliseconds to wait (0 = allowed). Bucket = hash {tokens, ts}. */
    static final String SCRIPT = """
            local capacity = tonumber(ARGV[1])
            local t = redis.call('TIME')
            local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
            local perMs = capacity / 60000
            local data = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
            local tokens = tonumber(data[1]) or capacity
            local ts = tonumber(data[2]) or now
            tokens = math.min(capacity, tokens + math.max(0, now - ts) * perMs)
            local wait = 0
            if tokens >= 1 then
              tokens = tokens - 1
            else
              wait = math.ceil((1 - tokens) / perMs)
            end
            redis.call('HSET', KEYS[1], 'tokens', tostring(tokens), 'ts', tostring(now))
            redis.call('PEXPIRE', KEYS[1], 120000)
            return wait
            """;

    private final StringRedisTemplate redis;
    private final LocalRateLimiter fallback;
    private final DefaultRedisScript<Long> script = new DefaultRedisScript<>(SCRIPT, Long.class);
    private final AtomicReference<Instant> lastWarning = new AtomicReference<>(Instant.EPOCH);

    public RedisRateLimiter(StringRedisTemplate redis, LocalRateLimiter fallback) {
        this.redis = redis;
        this.fallback = fallback;
    }

    @Override
    public long tryAcquire(String key, int perMinute) {
        try {
            Long waitMs = redis.execute(script, List.of("urbanpulse:ratelimit:" + key + "|" + perMinute),
                    String.valueOf(perMinute));
            long ms = waitMs == null ? 0 : waitMs;
            return ms == 0 ? 0 : Math.max(1, (ms + 999) / 1000);
        } catch (RuntimeException e) {
            warn(e);
            return fallback.tryAcquire(key, perMinute);
        }
    }

    private void warn(RuntimeException e) {
        Instant now = Instant.now();
        Instant last = lastWarning.get();
        if (now.isAfter(last.plus(WARN_EVERY)) && lastWarning.compareAndSet(last, now)) {
            log.warn("Rate limiter: Redis unavailable, limiting per instance instead ({})", e.toString());
        }
    }
}
