package com.urbanpulse.service;

import com.urbanpulse.model.Status;

/**
 * Thrown when a status change isn't allowed by the lifecycle (see {@link Status}).
 * Translated to 409 Conflict by {@link com.urbanpulse.api.ApiExceptionHandler}.
 */
public class InvalidStatusTransitionException extends RuntimeException {

    public InvalidStatusTransitionException(Status from, Status to) {
        super("Cannot move a complaint from " + from + " to " + to
                + "; allowed next status: " + from.allowedNext());
    }
}
