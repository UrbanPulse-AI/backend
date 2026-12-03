package com.urbanpulse.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

/**
 * The citizen's verdict on a resolution: a 1-5 rating, whether the problem is
 * really solved, and an optional comment. One per resolution cycle ({@code cycle}
 * is the complaint's reopen count when the feedback was given), so a reopened and
 * re-resolved complaint can be rated again.
 */
@Entity
@Table(name = "complaint_feedback",
        indexes = @Index(name = "idx_complaint_feedback_complaint", columnList = "complaintId"),
        uniqueConstraints = @UniqueConstraint(name = "uq_feedback_per_cycle", columnNames = {"complaintId", "cycle"}))
public class ComplaintFeedback {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @Column(nullable = false)
    private Long complaintId;

    @Column(nullable = false)
    private int cycle;

    @Column(nullable = false)
    private int rating;

    @Column(nullable = false)
    private boolean resolved;

    @Column(length = 1000)
    private String comment;

    @Column(nullable = false)
    private Instant createdAt;

    public ComplaintFeedback() {
    }

    public ComplaintFeedback(Long complaintId, int cycle, int rating, boolean resolved, String comment, Instant createdAt) {
        this.complaintId = complaintId;
        this.cycle = cycle;
        this.rating = rating;
        this.resolved = resolved;
        this.comment = comment;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public Long getComplaintId() {
        return complaintId;
    }

    public int getCycle() {
        return cycle;
    }

    public int getRating() {
        return rating;
    }

    public boolean isResolved() {
        return resolved;
    }

    public String getComment() {
        return comment;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
