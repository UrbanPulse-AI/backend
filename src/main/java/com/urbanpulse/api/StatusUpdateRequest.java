package com.urbanpulse.api;

import com.urbanpulse.model.Status;

/**
 * Inbound payload for PATCH /api/complaints/{id}/status.
 */
public class StatusUpdateRequest {

    private Status status;

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }
}
