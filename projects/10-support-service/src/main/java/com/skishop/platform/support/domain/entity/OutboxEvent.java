package com.skishop.platform.support.domain.entity;

import com.github.f4b6a3.ulid.UlidCreator;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * Outbox Event entity for implementing the transactional outbox pattern.
 * Ensures reliable event publishing with at-least-once delivery guarantees.
 */
@Entity
@Table(name = "outbox_event", indexes = {
    @Index(name = "idx_outbox_dispatched", columnList = "dispatched_at"),
    @Index(name = "idx_outbox_created_attempt", columnList = "created_at, attempt")
})
public class OutboxEvent {

    @Id
    @Column(name = "event_id", nullable = false, length = 26)
    private String eventId;

    @Column(name = "aggregate_type", nullable = false, length = 100)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false, length = 26)
    private String aggregateId;

    @Column(name = "event_type", nullable = false, length = 200)
    private String eventType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> payload;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "dispatched_at")
    private Instant dispatchedAt;

    @Column(name = "attempt", nullable = false)
    private Integer attempt = 0;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    protected OutboxEvent() {
        // JPA constructor
    }

    public OutboxEvent(String aggregateType, String aggregateId, String eventType, Map<String, Object> payload) {
        this.eventId = UlidCreator.getMonotonicUlid().toString();
        this.aggregateType = Objects.requireNonNull(aggregateType, "aggregateType cannot be null");
        this.aggregateId = Objects.requireNonNull(aggregateId, "aggregateId cannot be null");
        this.eventType = Objects.requireNonNull(eventType, "eventType cannot be null");
        this.payload = Objects.requireNonNull(payload, "payload cannot be null");
        this.createdAt = Instant.now();
        this.attempt = 0;
    }

    public void markDispatched() {
        this.dispatchedAt = Instant.now();
    }

    public void incrementAttempt() {
        this.attempt++;
    }

    public void recordError(String error) {
        this.lastError = error;
        incrementAttempt();
    }

    public boolean isDispatched() {
        return dispatchedAt != null;
    }

    public boolean exceedsMaxAttempts(int maxAttempts) {
        return attempt >= maxAttempts;
    }

    // Getters
    public String getEventId() {
        return eventId;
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

    public Map<String, Object> getPayload() {
        return payload;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getDispatchedAt() {
        return dispatchedAt;
    }

    public Integer getAttempt() {
        return attempt;
    }

    public String getLastError() {
        return lastError;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        OutboxEvent that = (OutboxEvent) o;
        return Objects.equals(eventId, that.eventId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(eventId);
    }
}
