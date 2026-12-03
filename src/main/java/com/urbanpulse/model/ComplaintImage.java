package com.urbanpulse.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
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
 * A photo attached to a complaint. The bytes live on disk (see ImageStorage);
 * this row records which file belongs to which complaint. The stored name is a
 * random UUID, which is also the public URL key, so photos cannot be enumerated.
 */
@Entity
@Table(name = "complaint_images", indexes = @Index(name = "idx_complaint_images_complaint", columnList = "complaintId"))
public class ComplaintImage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @Column(nullable = false)
    private Long complaintId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ImageKind kind;

    @JsonIgnore
    @Column(nullable = false, unique = true, length = 64)
    private String storedName;

    @Column(nullable = false, length = 32)
    private String contentType;

    @Column(nullable = false)
    private long sizeBytes;

    @Column(nullable = false)
    private Instant uploadedAt;

    @JsonIgnore
    @Column
    private String uploadedBy;

    public ComplaintImage() {
    }

    public ComplaintImage(Long complaintId, ImageKind kind, String storedName, String contentType,
                          long sizeBytes, Instant uploadedAt, String uploadedBy) {
        this.complaintId = complaintId;
        this.kind = kind;
        this.storedName = storedName;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.uploadedAt = uploadedAt;
        this.uploadedBy = uploadedBy;
    }

    public Long getId() {
        return id;
    }

    public Long getComplaintId() {
        return complaintId;
    }

    public ImageKind getKind() {
        return kind;
    }

    public String getStoredName() {
        return storedName;
    }

    public String getContentType() {
        return contentType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public Instant getUploadedAt() {
        return uploadedAt;
    }

    public String getUploadedBy() {
        return uploadedBy;
    }

    /** Where the browser loads the photo from (no login needed; the name is unguessable). */
    public String getUrl() {
        return "/api/public/images/" + storedName;
    }
}
