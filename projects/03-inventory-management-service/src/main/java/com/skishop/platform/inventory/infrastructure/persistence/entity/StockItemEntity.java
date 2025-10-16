package com.skishop.platform.inventory.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.OffsetDateTime;

@Entity
@Table(name = "stock_item", schema = "inventory")
public class StockItemEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false, length = 26)
    private String id;

    @Column(name = "sku", nullable = false, length = 64)
    private String sku;

    @Column(name = "product_name", nullable = false, length = 255)
    private String productName;

    @Column(name = "warehouse_id", nullable = false, length = 64)
    private String warehouseId;

    @Column(name = "total_quantity", nullable = false)
    private int totalQuantity;

    @Column(name = "available_quantity", nullable = false)
    private int availableQuantity;

    @Column(name = "reserved_quantity", nullable = false)
    private int reservedQuantity;

    @Column(name = "safety_stock", nullable = false)
    private int safetyStock;

    @Column(name = "damaged_quantity", nullable = false)
    private int damagedQuantity;

    @Column(name = "discontinued", nullable = false)
    private boolean discontinued;

    @Column(name = "channel", nullable = false, length = 32)
    private String channel;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected StockItemEntity() {
        // JPA
    }

    public StockItemEntity(
            String id,
            String sku,
            String productName,
            String warehouseId,
            int totalQuantity,
            int availableQuantity,
            int reservedQuantity,
            int safetyStock,
            int damagedQuantity,
            boolean discontinued,
            String channel,
            OffsetDateTime updatedAt,
            OffsetDateTime createdAt) {
        this.id = id;
        this.sku = sku;
        this.productName = productName;
        this.warehouseId = warehouseId;
        this.totalQuantity = totalQuantity;
        this.availableQuantity = availableQuantity;
        this.reservedQuantity = reservedQuantity;
        this.safetyStock = safetyStock;
        this.damagedQuantity = damagedQuantity;
        this.discontinued = discontinued;
        this.channel = channel;
        this.updatedAt = updatedAt;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public String getProductName() {
        return productName;
    }

    public String getWarehouseId() {
        return warehouseId;
    }

    public int getTotalQuantity() {
        return totalQuantity;
    }

    public int getAvailableQuantity() {
        return availableQuantity;
    }

    public int getReservedQuantity() {
        return reservedQuantity;
    }

    public int getSafetyStock() {
        return safetyStock;
    }

    public int getDamagedQuantity() {
        return damagedQuantity;
    }

    public boolean isDiscontinued() {
        return discontinued;
    }

    public String getChannel() {
        return channel;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public long getVersion() {
        return version;
    }

    public void applyCatalogUpdate(String productName, boolean discontinued, int safetyStock, OffsetDateTime timestamp) {
        this.productName = productName;
        this.discontinued = discontinued;
        this.safetyStock = safetyStock;
        this.updatedAt = timestamp;
    }

    public void updateSafetyStock(int safetyStock, OffsetDateTime timestamp) {
        this.safetyStock = safetyStock;
        this.updatedAt = timestamp;
    }

    public void adjustQuantity(int delta, OffsetDateTime timestamp) {
        int newAvailable = this.availableQuantity + delta;
        int newTotal = this.totalQuantity + delta;
        if (newAvailable < 0) {
            throw new IllegalStateException("Adjustment would result in negative available quantity");
        }
        if (newTotal < this.reservedQuantity + this.damagedQuantity) {
            throw new IllegalStateException("Adjustment would reduce total quantity below reserved/damaged amount");
        }
        this.availableQuantity = newAvailable;
        this.totalQuantity = newTotal;
        this.updatedAt = timestamp;
    }

    public void adjustDamagedQuantity(int delta, OffsetDateTime timestamp) {
        int newDamaged = this.damagedQuantity + delta;
        if (newDamaged < 0) {
            throw new IllegalStateException("Damaged quantity cannot be negative");
        }
        int newAvailable = this.availableQuantity - delta;
        if (delta > 0 && newAvailable < 0) {
            throw new IllegalStateException("Damaged adjustment would result in negative available quantity");
        }
        this.damagedQuantity = newDamaged;
        this.availableQuantity = newAvailable;
        this.totalQuantity = this.totalQuantity + delta;
        this.updatedAt = timestamp;
    }

    public void reserveQuantity(int quantity, OffsetDateTime timestamp) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Reservation quantity must be positive");
        }
        if (availableQuantity < quantity) {
            throw new IllegalStateException("Insufficient available quantity to reserve");
        }
        this.availableQuantity -= quantity;
        this.reservedQuantity += quantity;
        this.updatedAt = timestamp;
    }

    public void confirmQuantity(int quantity, OffsetDateTime timestamp) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Confirmed quantity must be positive");
        }
        if (reservedQuantity < quantity) {
            throw new IllegalStateException("Cannot confirm more than reserved quantity");
        }
        this.reservedQuantity -= quantity;
        this.updatedAt = timestamp;
    }

    public void releaseQuantity(int quantity, OffsetDateTime timestamp) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Release quantity must be positive");
        }
        if (reservedQuantity < quantity) {
            throw new IllegalStateException("Cannot release more than reserved quantity");
        }
        this.reservedQuantity -= quantity;
        this.availableQuantity += quantity;
        this.updatedAt = timestamp;
    }
}
