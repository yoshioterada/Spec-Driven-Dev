package com.skishop.platform.usermanagement.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.Objects;

@Entity
@Table(name = "outbox_event")
public class OutboxEvent {

    @Id
    @Column(length = 26, nullable = false, updatable = false)
    private String id;

    @Column(name = "aggregate_type", length = 128, nullable = false)
    private String aggregateType;

    @Column(name = "aggregate_id", length = 64, nullable = false)
    private String aggregateId;

    @Column(name = "event_type", length = 128, nullable = false)
    private String eventType;

    @Column(name = "payload", columnDefinition = "text", nullable = false)
    private String payload;

    @Column(name = "metadata", columnDefinition = "text")
    private String metadata;

    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "processed_at")
    private OffsetDateTime processedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false)
    private OutboxEventStatus status;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "last_error", columnDefinition = "text")
    private String lastError;

    @Column(name = "signature", length = 256, nullable = false)
    private String signature;

    @Column(name = "signature_key_id", length = 128, nullable = false)
    private String signatureKeyId;

    protected OutboxEvent() {
        // JPA
    }

    public OutboxEvent(
            String id,
            String aggregateType,
            String aggregateId,
            String eventType,
            String payload,
            String metadata,
            OffsetDateTime occurredAt,
            String signature,
            String signatureKeyId) {
        this.id = Objects.requireNonNull(id);
        this.aggregateType = Objects.requireNonNull(aggregateType);
        this.aggregateId = Objects.requireNonNull(aggregateId);
        this.eventType = Objects.requireNonNull(eventType);
        this.payload = Objects.requireNonNull(payload);
        this.metadata = metadata;
        this.occurredAt = Objects.requireNonNull(occurredAt);
        this.createdAt = OffsetDateTime.now();
        this.status = OutboxEventStatus.PENDING;
        this.retryCount = 0;
        this.signature = Objects.requireNonNull(signature);
        this.signatureKeyId = Objects.requireNonNull(signatureKeyId);
    }

    public String getId() {
        return id;
    }

    public String getAggregateType() {
        return aggregateType;
    }

    public String getAggregateId() {
        return aggregateId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getPayload() {
        return payload;
    }

    public String getMetadata() {
        return metadata;
    }

    public OffsetDateTime getOccurredAt() {
        return occurredAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getProcessedAt() {
        return processedAt;
    }

    public OutboxEventStatus getStatus() {
        return status;
    }

    public int getRetryCount() {
        return retryCount;
    }

    public String getLastError() {
        return lastError;
    }

    public String getSignature() {
        return signature;
    }

    public String getSignatureKeyId() {
        return signatureKeyId;
    }

    public void markInProgress() {
        this.status = OutboxEventStatus.IN_PROGRESS;
    }

    public void markSent(OffsetDateTime processedAt) {
        this.status = OutboxEventStatus.SENT;
        this.processedAt = processedAt;
        this.lastError = null;
    }

    public void markForRetry(String errorMessage) {
        this.retryCount += 1;
        this.status = OutboxEventStatus.PENDING;
        this.lastError = errorMessage;
        this.processedAt = null;
    }

    public void markFailed(String errorMessage, OffsetDateTime processedAt) {
        this.status = OutboxEventStatus.FAILED;
        this.processedAt = processedAt;
        this.lastError = errorMessage;
    }
}
