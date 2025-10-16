package com.skishop.platform.sales.domain.model;

import com.github.f4b6a3.ulid.UlidCreator;
import jakarta.persistence.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.ZonedDateTime;
import java.util.Objects;

@Entity
@Table(name = "outbox_event")
@EntityListeners(AuditingEntityListener.class)
public class OutboxEvent {
    
    @Id
    @Column(length = 26)
    private String id;
    
    @Column(nullable = false, length = 100)
    private String type;
    
    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;
    
    @Column(name = "correlation_id", length = 100)
    private String correlationId;
    
    @Column(name = "trace_id", length = 100)
    private String traceId;
    
    @Column(name = "schema_version", length = 20)
    private String schemaVersion;
    
    @Column(name = "producer", length = 100)
    private String producer;
    
    @CreatedDate
    @Column(name = "occurred_at", nullable = false)
    private ZonedDateTime occurredAt;
    
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OutboxStatus status;
    
    @Column(name = "published_at")
    private ZonedDateTime publishedAt;
    
    @Column(name = "retry_count")
    private Integer retryCount;
    
    protected OutboxEvent() {
        // JPA
    }
    
    public OutboxEvent(String type, String payload, String correlationId, String traceId) {
        this.id = UlidCreator.getMonotonicUlid().toLowerCase();
        this.type = Objects.requireNonNull(type, "Type cannot be null");
        this.payload = Objects.requireNonNull(payload, "Payload cannot be null");
        this.correlationId = correlationId;
        this.traceId = traceId;
        this.status = OutboxStatus.PENDING;
        this.retryCount = 0;
        this.producer = "sales-management-service";
        this.schemaVersion = "1.0.0";
    }
    
    public void markPublished() {
        this.status = OutboxStatus.PUBLISHED;
        this.publishedAt = ZonedDateTime.now();
    }
    
    public void markFailed() {
        this.status = OutboxStatus.FAILED;
        this.retryCount++;
    }
    
    // Getters
    public String getId() {
        return id;
    }
    
    public String getType() {
        return type;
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
    
    public String getSchemaVersion() {
        return schemaVersion;
    }
    
    public String getProducer() {
        return producer;
    }
    
    public ZonedDateTime getOccurredAt() {
        return occurredAt;
    }
    
    public OutboxStatus getStatus() {
        return status;
    }
    
    public ZonedDateTime getPublishedAt() {
        return publishedAt;
    }
    
    public Integer getRetryCount() {
        return retryCount;
    }
}
