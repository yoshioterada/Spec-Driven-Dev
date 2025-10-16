package com.skishop.platform.inventory.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "return_hold", schema = "inventory")
public class ReturnHoldEntity {

    public enum Status {
        PENDING_INSPECTION,
        RESTOCKED,
        SCRAPPED
    }

    @Id
    @Column(name = "id", nullable = false, updatable = false, length = 26)
    private String id;

    @Column(name = "rma_id", nullable = false, length = 64)
    private String rmaId;

    @Column(name = "reservation_id", nullable = false, length = 26)
    private String reservationId;

    @Column(name = "sku", nullable = false, length = 64)
    private String sku;

    @Column(name = "warehouse_id", nullable = false, length = 64)
    private String warehouseId;

    @Column(name = "quantity", nullable = false)
    private int quantity;

    @Column(name = "restock_eligible", nullable = false)
    private boolean restockEligible;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private Status status;

    @Column(name = "reason", length = 255)
    private String reason;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected ReturnHoldEntity() {
        // JPA
    }

    public ReturnHoldEntity(
            String id,
            String rmaId,
            String reservationId,
            String sku,
            String warehouseId,
            int quantity,
            boolean restockEligible,
            Status status,
            String reason,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt) {
        this.id = id;
        this.rmaId = rmaId;
        this.reservationId = reservationId;
        this.sku = sku;
        this.warehouseId = warehouseId;
        this.quantity = quantity;
        this.restockEligible = restockEligible;
        this.status = status;
        this.reason = reason;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public String getId() {
        return id;
    }

    public String getRmaId() {
        return rmaId;
    }

    public String getReservationId() {
        return reservationId;
    }

    public String getSku() {
        return sku;
    }

    public String getWarehouseId() {
        return warehouseId;
    }

    public int getQuantity() {
        return quantity;
    }

    public boolean isRestockEligible() {
        return restockEligible;
    }

    public Status getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void update(int quantity, boolean restockEligible, String reason, OffsetDateTime timestamp) {
        this.quantity = quantity;
        this.restockEligible = restockEligible;
        this.reason = reason;
        this.updatedAt = timestamp;
    }

    public void markRestocked(OffsetDateTime timestamp) {
        this.status = Status.RESTOCKED;
        this.updatedAt = timestamp;
    }

    public void markScrapped(OffsetDateTime timestamp) {
        this.status = Status.SCRAPPED;
        this.updatedAt = timestamp;
    }
}
