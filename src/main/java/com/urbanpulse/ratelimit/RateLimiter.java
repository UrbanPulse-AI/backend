package com.urbanpulse.ratelimit;

/** Token-bucket limiting: each client may burst up to {@code perMinute} requests, then gets that steady rate. */
public interface RateLimiter {

    /** 0 if the request may go ahead, otherwise the seconds to wait (at least 1). Never throws. */
    long tryAcquire(String key, int perMinute);
}
