package com.urbanpulse.cache;

import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Version kept in Redis (INCR is atomic), so every backend instance sees the same
 * one: a change committed on instance A makes instance B's cached entries stale too.
 */
public class RedisDataVersion implements DataVersion {

    static final String KEY = "urbanpulse:version:complaints";

    private final StringRedisTemplate redis;

    public RedisDataVersion(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public long current() {
        String value = redis.opsForValue().get(KEY);
        return value == null ? 0 : Long.parseLong(value);
    }

    @Override
    public void bump() {
        redis.opsForValue().increment(KEY);
    }
}
