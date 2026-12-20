package com.urbanpulse.ratelimit;

/**
 * Classic token bucket: holds up to {@code capacity} tokens and refills
 * {@code capacity} tokens per minute, continuously. Each request takes one token,
 * so a client can burst up to the capacity, then gets a steady rate.
 */
class TokenBucket {

    private static final long NANOS_PER_MINUTE = 60_000_000_000L;

    private final int capacity;
    private final double tokensPerNano;
    private double tokens;
    private long lastRefill;

    TokenBucket(int capacity, long nowNanos) {
        this.capacity = capacity;
        this.tokensPerNano = (double) capacity / NANOS_PER_MINUTE;
        this.tokens = capacity;
        this.lastRefill = nowNanos;
    }

    /** Takes a token and returns 0, or returns how many nanoseconds until one is available. */
    synchronized long tryTake(long nowNanos) {
        tokens = Math.min(capacity, tokens + (nowNanos - lastRefill) * tokensPerNano);
        lastRefill = nowNanos;
        if (tokens >= 1) {
            tokens -= 1;
            return 0;
        }
        return (long) Math.ceil((1 - tokens) / tokensPerNano);
    }
}
