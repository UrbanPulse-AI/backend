package com.urbanpulse.model;

/**
 * Lifecycle state of a complaint, used for SLA tracking and accountability.
 */
public enum Status {
    RECEIVED,
    ASSIGNED,
    IN_PROGRESS,
    RESOLVED
}
