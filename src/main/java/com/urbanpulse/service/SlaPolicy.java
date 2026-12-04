package com.urbanpulse.service;

import com.urbanpulse.model.Category;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Resolution-time SLA per complaint category.
 *
 * Turnaround times are a starting judgment call for the skeleton (safety-
 * sensitive categories get shorter windows); expect these to be revisited
 * once real department capacity data is available.
 */
@Component
public class SlaPolicy {

    /**
     * Compute the resolution deadline for a complaint created at {@code createdAt}.
     */
    public Instant deadlineFor(Category category, Instant createdAt) {
        return createdAt.plus(turnaroundFor(category));
    }

    /** How long the department has to resolve a complaint of this category. */
    public Duration turnaroundFor(Category category) {
        return switch (category) {
            case WATER_LEAKAGE -> Duration.ofDays(1);
            case GARBAGE -> Duration.ofDays(2);
            case POTHOLE, DRAINAGE -> Duration.ofDays(3);
            case STREETLIGHT -> Duration.ofDays(5);
            case ILLEGAL_CONSTRUCTION -> Duration.ofDays(7);
        };
    }
}
