package com.urbanpulse.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One row per status change of a complaint: the authoritative audit trail, so
 * resolution time and reopen cycles can be reconstructed even though
 * {@link Complaint#getStatus()} only holds the current value.
 *
 * complaintId is mapped as a plain column so entries can be written without
 * loading the complaint, but the Flyway schema (V1__initial_schema.sql) makes it
 * a real foreign key to complaints(id) with ON DELETE CASCADE.
 */
@Entity
@Table(name = "status_history", indexes = @Index(name = "idx_status_history_complaint", columnList = "complaintId"))
public class StatusHistoryEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long complaintId;

    /** Previous status; null for the initial entry written when the complaint is filed. */
    @Enumerated(EnumType.STRING)
    @Column
    private Status fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status toStatus;

    @Column(nullable = false)
    private Instant changedAt;

    /** Username that made the change when authentication is enabled; null otherwise. */
    @Column
    private String changedBy;

    public StatusHistoryEntry() {
    }

    public StatusHistoryEntry(Long complaintId, Status fromStatus, Status toStatus, Instant changedAt, String changedBy) {
        this.complaintId = complaintId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.changedAt = changedAt;
        this.changedBy = changedBy;
    }

    public Long getId() {
        return id;
    }

    public Long getComplaintId() {
        return complaintId;
    }

    public Status getFromStatus() {
        return fromStatus;
    }

    public Status getToStatus() {
        return toStatus;
    }

    public Instant getChangedAt() {
        return changedAt;
    }

    public String getChangedBy() {
        return changedBy;
    }
}
