package com.urbanpulse.api;

import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;

import java.time.Instant;

/** What the public city map shows about a complaint: no description, filer or ticket id. */
public record PublicMarker(Long id, Category category, Status status, String department,
                           double latitude, double longitude, Instant createdAt, boolean overdue) {

    static PublicMarker of(Complaint c, Instant now) {
        boolean overdue = c.getStatus() != Status.RESOLVED && c.getSlaDeadline() != null && c.getSlaDeadline().isBefore(now);
        return new PublicMarker(c.getId(), c.getCategory(), c.getStatus(), c.getDepartment(),
                c.getLatitude(), c.getLongitude(), c.getCreatedAt(), overdue);
    }
}
