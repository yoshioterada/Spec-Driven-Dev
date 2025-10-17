package com.skishop.platform.aiadvise.domain;

import com.github.f4b6a3.ulid.Ulid;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * OutboxMessage entity - implements transactional outbox pattern
 * for reliable event publishing to Azure Service Bus.
 */
@Entity
@Table(name = "outbox_message", schema = "aiadv",
       indexes = {
           @Index(name = "idx_outbox_status_created", columnList = "status,created_at")
       })
@EntityListeners(AuditingEntityListener.class)
public class OutboxMessage {

    @Id
    @Column(length = 26, nullable = false)
    private String id;

    @Column(name = "event_type", length = 100, nullable = false)
    private String eventType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> payload = new HashMap<>();

    @Column(length = 20, nullable = false)
    private String status = "PENDING";

    @Column(name = "retry_count")
    private int retryCount = 0;

    @Column(name = "last_error", columnDefinition = "text")
    private String lastError;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    protected OutboxMessage() {
    }

    public OutboxMessage(String eventType, Map<String, Object> payload) {
        this.id = Ulid.fast().toString();
        this.eventType = eventType;
        this.payload = payload != null ? new HashMap<>(payload) : new HashMap<>();
    }

    public void markAsProcessed() {
        this.status = "PROCESSED";
        this.processedAt = Instant.now();
    }

    public void markAsFailed(String error) {
        this.status = "FAILED";
        this.lastError = error;
        this.retryCount++;
    }

    public void resetForRetry() {
        this.status = "PENDING";
        this.retryCount++;
    }

    // Getters
    public String getId() {
        return id;
    }

    public String getEventType() {
        return eventType;
    }

    public Map<String, Object> getPayload() {
        return payload;
    }

    public String getStatus() {
        return status;
    }

    public int getRetryCount() {
        return retryCount;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }
}
