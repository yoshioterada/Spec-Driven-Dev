package com.skishop.platform.usermanagement.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.Objects;

@Entity
@Table(name = "profile_audit")
public class ProfileAudit {

    @Id
    @Column(length = 26, nullable = false, updatable = false)
    private String id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "profile_id", nullable = false)
    private Profile profile;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", length = 32, nullable = false)
    private ProfileAuditAction action;

    @Column(name = "changed_fields", columnDefinition = "text")
    private String changedFields;

    @Column(name = "before_hash", length = 128)
    private String beforeHash;

    @Column(name = "after_hash", length = 128, nullable = false)
    private String afterHash;

    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    protected ProfileAudit() {
        // JPA
    }

    public ProfileAudit(
            String id,
            Profile profile,
            ProfileAuditAction action,
            String changedFields,
            String beforeHash,
            String afterHash,
            OffsetDateTime occurredAt,
            String correlationId,
            String traceId) {
        this.id = Objects.requireNonNull(id);
        this.profile = Objects.requireNonNull(profile);
        this.action = Objects.requireNonNull(action);
        this.changedFields = changedFields;
        this.beforeHash = beforeHash;
        this.afterHash = Objects.requireNonNull(afterHash);
        this.occurredAt = Objects.requireNonNullElseGet(occurredAt, OffsetDateTime::now);
        this.correlationId = correlationId;
        this.traceId = traceId;
    }

    public String getId() {
        return id;
    }

    public Profile getProfile() {
        return profile;
    }

    public ProfileAuditAction getAction() {
        return action;
    }

    public String getChangedFields() {
        return changedFields;
    }

    public String getBeforeHash() {
        return beforeHash;
    }

    public String getAfterHash() {
        return afterHash;
    }

    public OffsetDateTime getOccurredAt() {
        return occurredAt;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public String getTraceId() {
        return traceId;
    }
}
