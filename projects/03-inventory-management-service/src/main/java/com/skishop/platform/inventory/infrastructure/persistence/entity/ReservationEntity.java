package com.skishop.platform.inventory.infrastructure.persistence.entity;

import com.skishop.platform.inventory.domain.model.ReservationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.OffsetDateTime;

@Entity
@Table(name = "reservation", schema = "inventory")
public class ReservationEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false, length = 26)
    private String id;

    @Column(name = "order_id", nullable = false, length = 64)
    private String orderId;

    @Column(name = "sku", nullable = false, length = 64)
    private String sku;

    @Column(name = "warehouse_id", nullable = false, length = 64)
    private String warehouseId;

    @Column(name = "requested_quantity", nullable = false)
    private int requestedQuantity;

    @Column(name = "reserved_quantity", nullable = false)
    private int reservedQuantity;

    @Column(name = "confirmed_quantity", nullable = false)
    private int confirmedQuantity;

    @Column(name = "released_quantity", nullable = false)
    private int releasedQuantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private ReservationStatus status;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "ttl_seconds", nullable = false)
    private int ttlSeconds;

    @Column(name = "safety_stock_snapshot", nullable = false)
    private int safetyStockSnapshot;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Column(name = "idempotency_key", length = 64)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected ReservationEntity() {
        // JPA
    }

    public ReservationEntity(
            String id,
            String orderId,
            String sku,
            String warehouseId,
            int requestedQuantity,
            int reservedQuantity,
            int confirmedQuantity,
            int releasedQuantity,
            ReservationStatus status,
            OffsetDateTime expiresAt,
            int ttlSeconds,
            int safetyStockSnapshot,
            String correlationId,
            String traceId,
            String idempotencyKey,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt) {
        this.id = id;
        this.orderId = orderId;
        this.sku = sku;
        this.warehouseId = warehouseId;
        this.requestedQuantity = requestedQuantity;
        this.reservedQuantity = reservedQuantity;
        this.confirmedQuantity = confirmedQuantity;
        this.releasedQuantity = releasedQuantity;
        this.status = status;
        this.expiresAt = expiresAt;
        this.ttlSeconds = ttlSeconds;
        this.safetyStockSnapshot = safetyStockSnapshot;
        this.correlationId = correlationId;
        this.traceId = traceId;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public String getId() {
        return id;
    }

    public String getOrderId() {
        return orderId;
    }

    public String getSku() {
        return sku;
    }

    public String getWarehouseId() {
        return warehouseId;
    }

    public int getRequestedQuantity() {
        return requestedQuantity;
    }

    public int getReservedQuantity() {
        return reservedQuantity;
    }

    public int getConfirmedQuantity() {
        return confirmedQuantity;
    }

    public int getReleasedQuantity() {
        return releasedQuantity;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public int getTtlSeconds() {
        return ttlSeconds;
    }

    public int getSafetyStockSnapshot() {
        return safetyStockSnapshot;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public String getTraceId() {
        return traceId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }

    public int getOpenQuantity() {
        return reservedQuantity;
    }

    public void markUpdated(OffsetDateTime timestamp) {
        this.updatedAt = timestamp;
    }

    public void confirm(int quantity, OffsetDateTime timestamp) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Confirmed quantity must be positive");
        }
        if (reservedQuantity < quantity) {
            throw new IllegalStateException("Confirmed quantity exceeds reserved quantity");
        }
        this.reservedQuantity -= quantity;
        this.confirmedQuantity += quantity;
        updateStatusAfterMutation(timestamp);
    }

    public void release(int quantity, OffsetDateTime timestamp) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Release quantity must be positive");
        }
        if (reservedQuantity < quantity) {
            throw new IllegalStateException("Release quantity exceeds reserved quantity");
        }
        this.reservedQuantity -= quantity;
        this.releasedQuantity += quantity;
        updateStatusAfterMutation(timestamp);
    }

    public int expire(OffsetDateTime timestamp) {
        int remaining = this.reservedQuantity;
        this.reservedQuantity = 0;
        this.releasedQuantity += remaining;
        this.status = ReservationStatus.EXPIRED;
        this.updatedAt = timestamp;
        return remaining;
    }

    private void updateStatusAfterMutation(OffsetDateTime timestamp) {
        if (reservedQuantity == 0 && confirmedQuantity > 0 && releasedQuantity == 0) {
            this.status = ReservationStatus.CONFIRMED;
        } else if (reservedQuantity == 0 && releasedQuantity > 0 && confirmedQuantity == 0) {
            this.status = ReservationStatus.RELEASED;
        } else if (reservedQuantity > 0 && confirmedQuantity > 0) {
            this.status = ReservationStatus.PARTIALLY_CONFIRMED;
        } else if (reservedQuantity > 0 && releasedQuantity > 0) {
            this.status = ReservationStatus.PARTIALLY_RELEASED;
        }
        this.updatedAt = timestamp;
    }
}
