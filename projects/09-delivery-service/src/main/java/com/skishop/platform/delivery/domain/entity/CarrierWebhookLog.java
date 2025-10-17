package com.skishop.platform.delivery.domain.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Map;

@Entity
@Table(name = "carrier_webhook_log")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CarrierWebhookLog {
    
    @Id
    @Column(name = "webhook_id", nullable = false, length = 100)
    private String webhookId;
    
    @Column(name = "carrier_name", nullable = false, length = 50)
    private String carrierName;
    
    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;
    
    @Column(name = "shipment_id", length = 26)
    private String shipmentId;
    
    @Column(name = "tracking_number", length = 100)
    private String trackingNumber;
    
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", columnDefinition = "jsonb")
    private Map<String, Object> payload;
    
    @Column(name = "signature", length = 500)
    private String signature;
    
    @Column(name = "key_id", length = 50)
    private String keyId;
    
    @Column(name = "processing_status", nullable = false, length = 20)
    private String processingStatus; // RECEIVED, PROCESSED, FAILED, DUPLICATE
    
    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;
    
    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;
    
    @Column(name = "processed_at")
    private LocalDateTime processedAt;
    
    @PrePersist
    protected void onCreate() {
        if (receivedAt == null) {
            receivedAt = LocalDateTime.now();
        }
        if (processingStatus == null) {
            processingStatus = "RECEIVED";
        }
    }
}
