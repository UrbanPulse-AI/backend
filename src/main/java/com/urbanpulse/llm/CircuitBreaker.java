package com.urbanpulse.llm;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * A minimal circuit breaker. After {@code failureThreshold} failures in a row it
 * "opens" and refuses calls for {@code openFor}, so an LLM outage costs requests
 * nothing instead of a timeout each. After that one trial call is let through
 * ("half-open"): success closes the breaker, failure opens it again.
 */
public class CircuitBreaker {

    private final int failureThreshold;
    private final Duration openFor;
    private final Clock clock;

    private int consecutiveFailures;
    private Instant openUntil = Instant.MIN;
    private boolean trialInFlight;

    public CircuitBreaker(int failureThreshold, Duration openFor, Clock clock) {
        if (failureThreshold < 1) {
            throw new IllegalArgumentException("failureThreshold must be at least 1");
        }
        this.failureThreshold = failureThreshold;
        this.openFor = openFor;
        this.clock = clock;
    }

    /** True if a call may go ahead now. */
    public synchronized boolean tryAcquire() {
        if (consecutiveFailures < failureThreshold) {
            return true;
        }
        if (clock.instant().isBefore(openUntil) || trialInFlight) {
            return false;
        }
        trialInFlight = true; // half-open: exactly one trial
        return true;
    }

    public synchronized void recordSuccess() {
        consecutiveFailures = 0;
        trialInFlight = false;
    }

    public synchronized void recordFailure() {
        consecutiveFailures++;
        trialInFlight = false;
        if (consecutiveFailures >= failureThreshold) {
            openUntil = clock.instant().plus(openFor);
        }
    }

    public synchronized boolean isOpen() {
        return consecutiveFailures >= failureThreshold && clock.instant().isBefore(openUntil);
    }
}
