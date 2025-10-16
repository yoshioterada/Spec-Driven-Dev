package com.skishop.platform.usermanagement.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.Objects;

@Entity
@Table(name = "profile_deletion_request")
public class ProfileDeletionRequest {

    @Id
    @Column(length = 26, nullable = false, updatable = false)
    private String id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "profile_id", nullable = false)
    private Profile profile;

    @Column(name = "requested_by", length = 64, nullable = false)
    private String requestedBy;

    @Column(name = "reason", length = 256)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false)
    private ProfileDeletionStatus status;

    @Column(name = "batch_id", length = 64)
    private String batchId;

    @Column(name = "requested_at", nullable = false)
    private OffsetDateTime requestedAt;

    @Column(name = "processed_at")
    private OffsetDateTime processedAt;

    @Column(name = "last_error", columnDefinition = "text")
    private String lastError;

    @Column(name = "backup_code", length = 64)
    private String backupCode;

    protected ProfileDeletionRequest() {
        // JPA
    }

    public ProfileDeletionRequest(String id, Profile profile, String requestedBy, String reason) {
        this.id = Objects.requireNonNull(id);
        this.profile = Objects.requireNonNull(profile);
        this.requestedBy = Objects.requireNonNull(requestedBy);
        this.reason = reason;
        this.status = ProfileDeletionStatus.REQUESTED;
    }

    @PrePersist
    void onCreate() {
        requestedAt = OffsetDateTime.now();
    }

    public String getId() {
        return id;
    }

    public Profile getProfile() {
        return profile;
    }

    public String getRequestedBy() {
        return requestedBy;
    }

    public String getReason() {
        return reason;
    }

    public ProfileDeletionStatus getStatus() {
        return status;
    }

    public String getBatchId() {
        return batchId;
    }

    public OffsetDateTime getRequestedAt() {
        return requestedAt;
    }

    public OffsetDateTime getProcessedAt() {
        return processedAt;
    }

    public String getLastError() {
        return lastError;
    }

    public String getBackupCode() {
        return backupCode;
    }

    public void markProcessing(String batchId) {
        this.status = ProfileDeletionStatus.PROCESSING;
        this.batchId = batchId;
        this.lastError = null;
    }

    public void markCompleted() {
        this.status = ProfileDeletionStatus.COMPLETED;
        this.processedAt = OffsetDateTime.now();
        this.lastError = null;
    }

    public void markFailed(String message) {
        this.status = ProfileDeletionStatus.FAILED;
        this.lastError = message;
        this.processedAt = OffsetDateTime.now();
    }

    public void assignBackupCode(String backupCode) {
        this.backupCode = backupCode;
    }
}
