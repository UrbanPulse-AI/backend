package com.urbanpulse.service;

import com.urbanpulse.model.Category;
import com.urbanpulse.model.ComplaintFeedback;
import com.urbanpulse.model.ComplaintImage;
import com.urbanpulse.model.Status;

import java.time.Instant;
import java.util.List;

/**
 * Everything the citizen sees when tracking a ticket: where the complaint is, who
 * is answerable for it right now, the deadline, its timeline, photos, feedback and
 * the escalation ladder. Never contains usernames of officials or other citizens.
 */
public record TicketView(
        String ticketId,
        Category category,
        String description,
        String department,
        Status status,
        double latitude,
        double longitude,
        Instant createdAt,
        Instant slaDeadline,
        Instant resolvedAt,
        boolean overdue,
        int escalationLevel,
        String responsible,
        Instant escalatedAt,
        int reopenCount,
        boolean feedbackOpen,
        List<TimelineEntry> timeline,
        List<ComplaintImage> images,
        List<ComplaintFeedback> feedback,
        List<EscalationLadder.Step> ladder) {

    /** One step of the complaint's story. {@code by} is "Citizen", "Citizen feedback" or "Department". */
    public record TimelineEntry(Status fromStatus, Status toStatus, Instant at, String by) {
    }
}
