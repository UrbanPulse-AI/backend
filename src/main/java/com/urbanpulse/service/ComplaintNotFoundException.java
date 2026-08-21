package com.urbanpulse.service;

/**
 * Thrown when a complaint id has no matching record.
 * Translated to 404 by {@link com.urbanpulse.api.ApiExceptionHandler}.
 */
public class ComplaintNotFoundException extends RuntimeException {

    public ComplaintNotFoundException(Long id) {
        super("No complaint found with id " + id);
    }
}
