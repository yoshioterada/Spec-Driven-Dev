package com.skishop.platform.delivery.domain.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

/**
 * Entity representing a consumed event for idempotent event processing.
 * Tracks which events have been processed to prevent duplicate processing.
 */
@Entity
@Table(name = "consumed_event", indexes = {
    @Index(name = "idx_consumed_event_type", columnList = "event_type"),
    @Index(name = "idx_consumed_event_consumed_at", columnList = "consumed_at"),
    @Index(name = "idx_consumed_event_cleanup", columnList = "event_type, consumed_at")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ConsumedEvent {
    
    @Id
    @Column(name = "event_id", nullable = false, length = 100)
    private String eventId;
    
    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;
    
    @Column(name = "consumer_name", nullable = false, length = 100)
    private String consumerName;
    
    @Column(name = "consumed_at", nullable = false)
    private Instant consumedAt;
    
    @Column(name = "correlation_id", length = 100)
    private String correlationId;
}
