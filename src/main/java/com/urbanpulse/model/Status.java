package com.urbanpulse.model;

import java.util.EnumSet;
import java.util.Set;

/**
 * Lifecycle state of a complaint, used for SLA tracking and accountability.
 *
 * Allowed moves: RECEIVED -> ASSIGNED -> IN_PROGRESS -> RESOLVED, plus
 * IN_PROGRESS -> ASSIGNED (reassignment to another officer/department) and
 * RESOLVED -> IN_PROGRESS (reopen if the fix didn't hold). Steps can't be
 * skipped, so every complaint leaves a complete status trail.
 */
public enum Status {
    RECEIVED,
    ASSIGNED,
    IN_PROGRESS,
    RESOLVED;

    public Set<Status> allowedNext() {
        return switch (this) {
            case RECEIVED -> EnumSet.of(ASSIGNED);
            case ASSIGNED -> EnumSet.of(IN_PROGRESS);
            case IN_PROGRESS -> EnumSet.of(RESOLVED, ASSIGNED);
            case RESOLVED -> EnumSet.of(IN_PROGRESS);
        };
    }

    public boolean canTransitionTo(Status next) {
        return allowedNext().contains(next);
    }
}
