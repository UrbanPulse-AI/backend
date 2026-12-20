package com.urbanpulse.events;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One complaint event waiting to be sent to Kafka (the "transactional outbox").
 * It is inserted in the same database transaction as the change it describes, so
 * an event exists if and only if the change committed. {@link OutboxRelay} sends
 * it later and stamps {@code publishedAt}.
 */
@Entity
@Table(name = "outbox_events", indexes = @Index(name = "idx_outbox_unpublished", columnList = "publishedAt, id"))
public class OutboxEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Unique id consumers use to drop duplicates (delivery is at-least-once). */
    @Column(nullable = false, unique = true, length = 36)
    private String eventId;

    @Column(nullable = false)
    private Long complaintId;

    @Column(nullable = false, length = 32)
    private String eventType;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(length = 64)
    private String correlationId;

    @Column(nullable = false)
    private Instant createdAt;

    /** A relay owns the row until this time; after it, another relay may take it over. */
    private Instant claimedUntil;

    private Instant publishedAt;

    @Column(nullable = false)
    private int attempts;

    protected OutboxEvent() {
    }

    public OutboxEvent(String eventId, Long complaintId, String eventType, String payload, String correlationId,
                       Instant createdAt) {
        this.eventId = eventId;
        this.complaintId = complaintId;
        this.eventType = eventType;
        this.payload = payload;
        this.correlationId = correlationId;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public String getEventId() {
        return eventId;
    }

    public Long getComplaintId() {
        return complaintId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getPayload() {
        return payload;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getClaimedUntil() {
        return claimedUntil;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public int getAttempts() {
        return attempts;
    }
}
