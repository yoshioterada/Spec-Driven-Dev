package com.skishop.platform.sales.domain.model;

import com.github.f4b6a3.ulid.UlidCreator;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

@Entity
@Table(name = "order_history")
public class OrderHistory {
    
    @Id
    @Column(length = 26)
    private String id;
    
    @Column(name = "order_id", nullable = false, length = 26)
    private String orderId;
    
    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;
    
    @Column(name = "from_status", length = 50)
    private String fromStatus;
    
    @Column(name = "to_status", nullable = false, length = 50)
    private String toStatus;
    
    @Column(length = 100)
    private String actor;
    
    @Column(columnDefinition = "TEXT")
    private String reason;
    
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> metadata = new HashMap<>();
    
    @Column(name = "occurred_at", nullable = false)
    private ZonedDateTime occurredAt;
    
    protected OrderHistory() {
        // JPA
    }
    
    public OrderHistory(String orderId, String eventType, String fromStatus, String toStatus, String actor) {
        this.id = UlidCreator.getMonotonicUlid().toLowerCase();
        this.orderId = Objects.requireNonNull(orderId, "Order ID cannot be null");
        this.eventType = Objects.requireNonNull(eventType, "Event type cannot be null");
        this.fromStatus = fromStatus;
        this.toStatus = Objects.requireNonNull(toStatus, "To status cannot be null");
        this.actor = actor;
        this.occurredAt = ZonedDateTime.now();
    }
    
    public void setReason(String reason) {
        this.reason = reason;
    }
    
    public void addMetadata(String key, Object value) {
        this.metadata.put(key, value);
    }
    
    // Getters
    public String getId() {
        return id;
    }
    
    public String getOrderId() {
        return orderId;
    }
    
    public String getEventType() {
        return eventType;
    }
    
    public String getFromStatus() {
        return fromStatus;
    }
    
    public String getToStatus() {
        return toStatus;
    }
    
    public String getActor() {
        return actor;
    }
    
    public String getReason() {
        return reason;
    }
    
    public Map<String, Object> getMetadata() {
        return new HashMap<>(metadata);
    }
    
    public ZonedDateTime getOccurredAt() {
        return occurredAt;
    }
}
