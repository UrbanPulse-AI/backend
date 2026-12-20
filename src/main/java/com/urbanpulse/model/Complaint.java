package com.urbanpulse.model;

import com.fasterxml.jackson.annotation.JsonGetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * A municipal grievance reported by a citizen.
 *
 * Server-managed fields (id, status, department, createdAt) are set by the
 * backend, not the client. {@code department} and {@code slaDeadline} are
 * nullable — department is filled by the routing classifier, and the SLA
 * deadline is assigned once the complaint is routed.
 */
@Entity
@jakarta.persistence.EntityListeners(com.urbanpulse.cache.ComplaintChangeListener.class)
@Table(name = "complaints")
public class Complaint {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Public tracking id the citizen keeps, e.g. "UP-7K3M9QX2". Random rather than
     * sequential so nobody can walk through other people's tickets.
     */
    @Column(length = 16, nullable = false, unique = true, updatable = false)
    private String ticketId;

    /** 0 = with the department, 1 = Supervisor of the department, 2 = Municipal Commissioner. */
    @Column(nullable = false)
    private int escalationLevel;

    /** How many times the citizen reported a "resolved" complaint as not actually solved. */
    @Column(nullable = false)
    private int reopenCount;

    @Column(columnDefinition = "text", nullable = false)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Category category;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Column(nullable = false)
    private double latitude;

    @Column(nullable = false)
    private double longitude;

    /** Owning municipal department; null until the routing classifier assigns it. */
    @Column
    private String department;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    /** SLA resolution deadline; null until the complaint is routed. */
    @Column
    private Instant slaDeadline;

    /** When the complaint reached RESOLVED; null while open. Used to judge SLA compliance. */
    @Column
    private Instant resolvedAt;

    /**
     * Classifier confidence in [0,1] when the category was inferred from the
     * description; null when the citizen chose the category themselves.
     */
    @Column
    private Double categoryConfidence;

    /** When the SLA job escalated this complaint for breaching its deadline; null if never escalated. */
    @Column
    private Instant escalatedAt;

    /** Who it was escalated to, e.g. "Supervisor, Public Works Department". */
    @Column
    private String escalatedTo;

    /**
     * Username of the citizen who filed it when login is enabled; null otherwise.
     * Kept out of the JSON so the public map never exposes who reported what;
     * citizens find their own complaints through GET /api/complaints/mine.
     */
    @JsonIgnore
    @Column(length = 100)
    private String filedBy;

    public Complaint() {
    }

    @PrePersist
    void assignTicketId() {
        if (ticketId == null) {
            ticketId = TicketIds.next();
        }
    }

    @JsonIgnore
    public String getTicketId() {
        return ticketId;
    }

    /**
     * The ticket id as it appears in JSON: only for whoever may act on it (the filer,
     * officials, auditors; everyone when login is off). Holding the ticket id is what
     * lets someone give feedback or add photos, so other citizens never see it.
     */
    @JsonGetter("ticketId")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    String ticketIdForJson() {
        return TicketVisibility.allows(this) ? ticketId : null;
    }

    public void setTicketId(String ticketId) {
        this.ticketId = ticketId;
    }

    public int getEscalationLevel() {
        return escalationLevel;
    }

    public void setEscalationLevel(int escalationLevel) {
        this.escalationLevel = escalationLevel;
    }

    public int getReopenCount() {
        return reopenCount;
    }

    public void setReopenCount(int reopenCount) {
        this.reopenCount = reopenCount;
    }

    public String getFiledBy() {
        return filedBy;
    }

    public void setFiledBy(String filedBy) {
        this.filedBy = filedBy;
    }

    public Instant getEscalatedAt() {
        return escalatedAt;
    }

    public void setEscalatedAt(Instant escalatedAt) {
        this.escalatedAt = escalatedAt;
    }

    public String getEscalatedTo() {
        return escalatedTo;
    }

    public void setEscalatedTo(String escalatedTo) {
        this.escalatedTo = escalatedTo;
    }

    public Double getCategoryConfidence() {
        return categoryConfidence;
    }

    public void setCategoryConfidence(Double categoryConfidence) {
        this.categoryConfidence = categoryConfidence;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public void setResolvedAt(Instant resolvedAt) {
        this.resolvedAt = resolvedAt;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Category getCategory() {
        return category;
    }

    public void setCategory(Category category) {
        this.category = category;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public double getLatitude() {
        return latitude;
    }

    public void setLatitude(double latitude) {
        this.latitude = latitude;
    }

    public double getLongitude() {
        return longitude;
    }

    public void setLongitude(double longitude) {
        this.longitude = longitude;
    }

    public String getDepartment() {
        return department;
    }

    public void setDepartment(String department) {
        this.department = department;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getSlaDeadline() {
        return slaDeadline;
    }

    public void setSlaDeadline(Instant slaDeadline) {
        this.slaDeadline = slaDeadline;
    }
}
