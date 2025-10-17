package com.skishop.platform.point.domain.model;

import jakarta.persistence.*;
import java.time.OffsetDateTime;

@Entity
@Table(name = "points_balance")
public class PointsBalance {

    @Id
    @Column(name = "customer_id", nullable = false, length = 26)
    private String customerId;

    @Column(name = "available_points", nullable = false)
    private Long availablePoints = 0L;

    @Column(name = "reserved_points", nullable = false)
    private Long reservedPoints = 0L;

    @Enumerated(EnumType.STRING)
    @Column(name = "tier", nullable = false, length = 20)
    private TierLevel tier = TierLevel.BRONZE;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = OffsetDateTime.now();
        this.updatedAt = OffsetDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = OffsetDateTime.now();
    }

    public PointsBalance() {
    }

    public PointsBalance(String customerId) {
        this.customerId = customerId;
        this.availablePoints = 0L;
        this.reservedPoints = 0L;
        this.tier = TierLevel.BRONZE;
    }

    public String getCustomerId() {
        return customerId;
    }

    public void setCustomerId(String customerId) {
        this.customerId = customerId;
    }

    public Long getAvailablePoints() {
        return availablePoints;
    }

    public void setAvailablePoints(Long availablePoints) {
        this.availablePoints = availablePoints;
    }

    public Long getReservedPoints() {
        return reservedPoints;
    }

    public void setReservedPoints(Long reservedPoints) {
        this.reservedPoints = reservedPoints;
    }

    public TierLevel getTier() {
        return tier;
    }

    public void setTier(TierLevel tier) {
        this.tier = tier;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    /**
     * Accrues points to the available balance. Negative values are allowed for reversal.
     * Throws IllegalStateException if the operation would result in a negative balance.
     */
    public void accruePoints(Long points) {
        if (this.availablePoints + points < 0) {
            throw new IllegalStateException("Accrual would result in negative available points");
        }
        this.availablePoints += points;
    }

    public void deductPoints(Long points) {
        if (points < 0) {
            throw new IllegalArgumentException("Points to deduct must be non-negative");
        }
        if (this.availablePoints < points) {
            throw new IllegalStateException("Insufficient available points");
        }
        this.availablePoints -= points;
    }

    public void reservePoints(Long points) {
        if (points < 0) {
            throw new IllegalArgumentException("Points to reserve must be non-negative");
        }
        if (this.availablePoints < points) {
            throw new IllegalStateException("Insufficient available points for reservation");
        }
        this.availablePoints -= points;
        this.reservedPoints += points;
    }

    public void releaseReservation(Long points) {
        if (points < 0) {
            throw new IllegalArgumentException("Points to release must be non-negative");
        }
        if (this.reservedPoints < points) {
            throw new IllegalStateException("Insufficient reserved points to release");
        }
        this.reservedPoints -= points;
        this.availablePoints += points;
    }

    public void finalizeRedemption(Long points) {
        if (points < 0) {
            throw new IllegalArgumentException("Points to finalize must be non-negative");
        }
        if (this.reservedPoints < points) {
            throw new IllegalStateException("Insufficient reserved points to finalize");
        }
        this.reservedPoints -= points;
        // Points are consumed, not moved to available
    }
}
