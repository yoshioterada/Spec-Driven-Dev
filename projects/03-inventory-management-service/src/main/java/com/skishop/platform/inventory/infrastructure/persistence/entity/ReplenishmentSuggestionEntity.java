package com.skishop.platform.inventory.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "replenishment_suggestion", schema = "inventory")
public class ReplenishmentSuggestionEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false, length = 26)
    private String id;

    @Column(name = "sku", nullable = false, length = 64)
    private String sku;

    @Column(name = "warehouse_id", nullable = false, length = 64)
    private String warehouseId;

    @Column(name = "channel", nullable = false, length = 32)
    private String channel;

    @Column(name = "suggested_quantity", nullable = false)
    private int suggestedQuantity;

    @Column(name = "safety_stock", nullable = false)
    private int safetyStock;

    @Column(name = "available_quantity", nullable = false)
    private int availableQuantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private Status status;

    @Column(name = "reason", length = 255)
    private String reason;

    @Column(name = "lead_time_days")
    private Integer leadTimeDays;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Column(name = "acknowledged_at")
    private OffsetDateTime acknowledgedAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected ReplenishmentSuggestionEntity() {
        // JPA
    }

    public ReplenishmentSuggestionEntity(
            String id,
            String sku,
            String warehouseId,
            String channel,
            int suggestedQuantity,
            int safetyStock,
            int availableQuantity,
            Status status,
            String reason,
            Integer leadTimeDays,
            String correlationId,
            String traceId,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt) {
        this.id = id;
        this.sku = sku;
        this.warehouseId = warehouseId;
        this.channel = channel;
        this.suggestedQuantity = suggestedQuantity;
        this.safetyStock = safetyStock;
        this.availableQuantity = availableQuantity;
        this.status = status;
        this.reason = reason;
        this.leadTimeDays = leadTimeDays;
        this.correlationId = correlationId;
        this.traceId = traceId;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public String getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public String getWarehouseId() {
        return warehouseId;
    }

    public String getChannel() {
        return channel;
    }

    public int getSuggestedQuantity() {
        return suggestedQuantity;
    }

    public int getSafetyStock() {
        return safetyStock;
    }

    public int getAvailableQuantity() {
        return availableQuantity;
    }

    public Status getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public Integer getLeadTimeDays() {
        return leadTimeDays;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public String getTraceId() {
        return traceId;
    }

    public OffsetDateTime getAcknowledgedAt() {
        return acknowledgedAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void updateSuggestedQuantity(int suggestedQuantity, int safetyStock, int availableQuantity, String reason, OffsetDateTime timestamp) {
        this.suggestedQuantity = suggestedQuantity;
        this.safetyStock = safetyStock;
        this.availableQuantity = availableQuantity;
        this.reason = reason;
        this.status = Status.OPEN;
        this.updatedAt = timestamp;
        this.acknowledgedAt = null;
    }

    public void markResolved(OffsetDateTime timestamp) {
        this.status = Status.RESOLVED;
        this.updatedAt = timestamp;
        this.acknowledgedAt = timestamp;
    }

    public enum Status {
        OPEN,
        RESOLVED
    }
}
