package com.skishop.platform.inventory.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "stock_snapshot", schema = "inventory")
public class StockSnapshotEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false, length = 26)
    private String id;

    @Column(name = "sku", nullable = false, length = 64)
    private String sku;

    @Column(name = "channel", nullable = false, length = 32)
    private String channel;

    @Column(name = "warehouse_id", nullable = false, length = 64)
    private String warehouseId;

    @Column(name = "available_quantity", nullable = false)
    private int availableQuantity;

    @Column(name = "reserved_quantity", nullable = false)
    private int reservedQuantity;

    @Column(name = "snapshot_time", nullable = false)
    private OffsetDateTime snapshotTime;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected StockSnapshotEntity() {
        // JPA
    }

    public StockSnapshotEntity(
            String id,
            String sku,
            String channel,
            String warehouseId,
            int availableQuantity,
            int reservedQuantity,
            OffsetDateTime snapshotTime,
            OffsetDateTime createdAt) {
        this.id = id;
        this.sku = sku;
        this.channel = channel;
        this.warehouseId = warehouseId;
        this.availableQuantity = availableQuantity;
        this.reservedQuantity = reservedQuantity;
        this.snapshotTime = snapshotTime;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public String getChannel() {
        return channel;
    }

    public String getWarehouseId() {
        return warehouseId;
    }

    public int getAvailableQuantity() {
        return availableQuantity;
    }

    public int getReservedQuantity() {
        return reservedQuantity;
    }

    public OffsetDateTime getSnapshotTime() {
        return snapshotTime;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
