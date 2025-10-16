package com.skishop.platform.inventory.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "stock_adjustment", schema = "inventory")
public class StockAdjustmentEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false, length = 26)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "stock_item_id", nullable = false)
    private StockItemEntity stockItem;

    @Column(name = "sku", nullable = false, length = 64)
    private String sku;

    @Column(name = "warehouse_id", nullable = false, length = 64)
    private String warehouseId;

    @Column(name = "channel", nullable = false, length = 32)
    private String channel;

    @Column(name = "delta_quantity", nullable = false)
    private int deltaQuantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "adjustment_type", nullable = false, length = 32)
    private AdjustmentType adjustmentType;

    @Column(name = "reason", length = 255)
    private String reason;

    @Column(name = "actor_hash", length = 128)
    private String actorHash;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    protected StockAdjustmentEntity() {
        // JPA
    }

    public StockAdjustmentEntity(
            String id,
            StockItemEntity stockItem,
            int deltaQuantity,
            AdjustmentType adjustmentType,
            String reason,
            String actorHash,
            String correlationId,
            String traceId,
            OffsetDateTime createdAt) {
        this.id = id;
        this.stockItem = stockItem;
        this.sku = stockItem.getSku();
        this.warehouseId = stockItem.getWarehouseId();
        this.channel = stockItem.getChannel();
        this.deltaQuantity = deltaQuantity;
        this.adjustmentType = adjustmentType;
        this.reason = reason;
        this.actorHash = actorHash;
        this.correlationId = correlationId;
        this.traceId = traceId;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public StockItemEntity getStockItem() {
        return stockItem;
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

    public int getDeltaQuantity() {
        return deltaQuantity;
    }

    public AdjustmentType getAdjustmentType() {
        return adjustmentType;
    }

    public String getReason() {
        return reason;
    }

    public String getActorHash() {
        return actorHash;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public String getTraceId() {
        return traceId;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public enum AdjustmentType {
        ON_HAND,
        SAFETY_STOCK,
        DAMAGED
    }
}
