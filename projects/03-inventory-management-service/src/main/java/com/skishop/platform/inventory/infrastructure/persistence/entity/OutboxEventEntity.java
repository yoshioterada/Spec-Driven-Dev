package com.skishop.platform.inventory.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "outbox_event", schema = "inventory")
public class OutboxEventEntity {

    public enum Status {
        PENDING,
        DISPATCHED,
        FAILED
    }

    @Id
    @Column(name = "id", nullable = false, updatable = false, length = 26)
    private String id;

    @Column(name = "aggregate_type", nullable = false, length = 128)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false, length = 64)
    private String aggregateId;

    @Column(name = "event_type", nullable = false, length = 128)
    private String eventType;

    @Lob
    @Column(name = "payload", nullable = false)
    private String payload;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private Status status;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "available_at", nullable = false)
    private OffsetDateTime availableAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "dispatched_at")
    private OffsetDateTime dispatchedAt;

    @Column(name = "last_error", length = 512)
    private String lastError;

    protected OutboxEventEntity() {
        // JPA
    }

    public OutboxEventEntity(
            String id,
            String aggregateType,
            String aggregateId,
            String eventType,
            String payload,
            String correlationId,
            String traceId,
            Status status,
            int retryCount,
            OffsetDateTime availableAt,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            OffsetDateTime dispatchedAt,
            String lastError) {
        this.id = id;
        this.aggregateType = aggregateType;
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.payload = payload;
        this.correlationId = correlationId;
        this.traceId = traceId;
        this.status = status;
        this.retryCount = retryCount;
        this.availableAt = availableAt;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.dispatchedAt = dispatchedAt;
        this.lastError = lastError;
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

    public String getCorrelationId() {
        return correlationId;
    }

    public String getTraceId() {
        return traceId;
    }

    public Status getStatus() {
        return status;
    }

    public int getRetryCount() {
        return retryCount;
    }

    public OffsetDateTime getAvailableAt() {
        return availableAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public OffsetDateTime getDispatchedAt() {
        return dispatchedAt;
    }

    public String getLastError() {
        return lastError;
    }

    public void markDispatched(OffsetDateTime timestamp) {
        this.status = Status.DISPATCHED;
        this.dispatchedAt = timestamp;
        this.updatedAt = timestamp;
        this.lastError = null;
    }

    public void markPending(OffsetDateTime timestamp, OffsetDateTime nextAvailableAt) {
        this.status = Status.PENDING;
        this.updatedAt = timestamp;
        this.availableAt = nextAvailableAt;
    }

    public void markFailed(OffsetDateTime timestamp, String errorMessage, OffsetDateTime nextAvailableAt) {
        this.status = Status.FAILED;
        this.updatedAt = timestamp;
        this.availableAt = nextAvailableAt;
        this.lastError = truncate(errorMessage);
    }

    public void incrementRetry() {
        this.retryCount += 1;
    }

    private String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 512 ? value : value.substring(0, 512);
    }
}
