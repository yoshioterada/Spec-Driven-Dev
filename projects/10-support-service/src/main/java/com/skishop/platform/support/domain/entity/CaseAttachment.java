package com.skishop.platform.support.domain.entity;

import com.github.f4b6a3.ulid.UlidCreator;
import jakarta.persistence.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.Objects;

/**
 * Case Attachment entity representing a file attached to a support case.
 * Stores metadata while actual file content is in Azure Blob Storage.
 */
@Entity
@Table(name = "support_case_attachment", indexes = {
    @Index(name = "idx_case_attachment_case", columnList = "case_id")
})
@EntityListeners(AuditingEntityListener.class)
public class CaseAttachment {

    @Id
    @Column(name = "attachment_id", nullable = false, length = 26)
    private String attachmentId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "case_id", nullable = false)
    private SupportCase supportCase;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "media_type", nullable = false, length = 100)
    private String mediaType;

    @Column(name = "storage_key", nullable = false, length = 500)
    private String storageKey;

    @Column(name = "size_bytes", nullable = false)
    private Long sizeBytes;

    @Column(name = "checksum", length = 64)
    private String checksum;

    @Column(name = "created_at", nullable = false)
    @CreatedDate
    private Instant createdAt;

    protected CaseAttachment() {
        // JPA constructor
    }

    public CaseAttachment(String fileName, String mediaType, String storageKey, Long sizeBytes, String checksum) {
        this.attachmentId = UlidCreator.getMonotonicUlid().toString();
        this.fileName = Objects.requireNonNull(fileName, "fileName cannot be null");
        this.mediaType = Objects.requireNonNull(mediaType, "mediaType cannot be null");
        this.storageKey = Objects.requireNonNull(storageKey, "storageKey cannot be null");
        this.sizeBytes = Objects.requireNonNull(sizeBytes, "sizeBytes cannot be null");
        this.checksum = checksum;
        
        if (sizeBytes > 25_000_000) {
            throw new IllegalArgumentException("Attachment size cannot exceed 25MB");
        }
    }

    // Getters and Setters
    public String getAttachmentId() {
        return attachmentId;
    }

    public SupportCase getSupportCase() {
        return supportCase;
    }

    public void setSupportCase(SupportCase supportCase) {
        this.supportCase = supportCase;
    }

    public String getFileName() {
        return fileName;
    }

    public String getMediaType() {
        return mediaType;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public Long getSizeBytes() {
        return sizeBytes;
    }

    public String getChecksum() {
        return checksum;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CaseAttachment that = (CaseAttachment) o;
        return Objects.equals(attachmentId, that.attachmentId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(attachmentId);
    }
}
