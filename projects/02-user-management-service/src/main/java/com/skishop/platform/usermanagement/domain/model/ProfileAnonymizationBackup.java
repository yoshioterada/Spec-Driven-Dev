package com.skishop.platform.usermanagement.domain.model;

import com.skishop.platform.usermanagement.domain.converter.EncryptedStringAttributeConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.Objects;

@Entity
@Table(name = "profile_anonymization_backup")
public class ProfileAnonymizationBackup {

    @Id
    @Column(length = 26, nullable = false, updatable = false)
    private String id;

    @Column(name = "profile_id", length = 26, nullable = false)
    private String profileId;

    @Column(name = "batch_id", length = 64, nullable = false)
    private String batchId;

    @Column(name = "backup_code", length = 64, nullable = false, unique = true)
    private String backupCode;

    @Convert(converter = EncryptedStringAttributeConverter.class)
    @Column(name = "payload_encrypted", columnDefinition = "text", nullable = false)
    private String payloadEncrypted;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "consumed_at")
    private OffsetDateTime consumedAt;

    protected ProfileAnonymizationBackup() {
        // JPA
    }

    public ProfileAnonymizationBackup(
            String id,
            String profileId,
            String batchId,
            String backupCode,
            String payloadEncrypted,
            OffsetDateTime expiresAt) {
        this.id = Objects.requireNonNull(id);
        this.profileId = Objects.requireNonNull(profileId);
        this.batchId = Objects.requireNonNull(batchId);
        this.backupCode = Objects.requireNonNull(backupCode);
        this.payloadEncrypted = Objects.requireNonNull(payloadEncrypted);
        this.expiresAt = Objects.requireNonNull(expiresAt);
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = OffsetDateTime.now();
        }
    }

    public String getId() {
        return id;
    }

    public String getProfileId() {
        return profileId;
    }

    public String getBatchId() {
        return batchId;
    }

    public String getBackupCode() {
        return backupCode;
    }

    public String getPayloadEncrypted() {
        return payloadEncrypted;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getConsumedAt() {
        return consumedAt;
    }

    public void markConsumed() {
        consumedAt = OffsetDateTime.now();
    }

    public boolean isExpired(OffsetDateTime reference) {
        return expiresAt.isBefore(reference);
    }
}
