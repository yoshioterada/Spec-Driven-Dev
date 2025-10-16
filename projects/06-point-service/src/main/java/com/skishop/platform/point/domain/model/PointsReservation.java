package com.skishop.platform.point.domain.model;

import jakarta.persistence.*;
import java.time.OffsetDateTime;

@Entity
@Table(name = "points_reservation", indexes = {
    @Index(name = "idx_reservation_customer_status", columnList = "customer_id, status"),
    @Index(name = "idx_reservation_expires", columnList = "expires_at")
})
public class PointsReservation {

    @Id
    @Column(name = "id", nullable = false, length = 26)
    private String id;

    @Column(name = "customer_id", nullable = false, length = 26)
    private String customerId;

    @Column(name = "points", nullable = false)
    private Long points;

    @Column(name = "cart_id", length = 100)
    private String cartId;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReservationStatus status = ReservationStatus.ACTIVE;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "finalized_at")
    private OffsetDateTime finalizedAt;

    @Column(name = "released_at")
    private OffsetDateTime releasedAt;

    @Column(name = "release_reason", length = 500)
    private String releaseReason;

    @PrePersist
    protected void onCreate() {
        this.createdAt = OffsetDateTime.now();
    }

    public PointsReservation() {
    }

    public PointsReservation(String id, String customerId, Long points, String cartId, OffsetDateTime expiresAt) {
        this.id = id;
        this.customerId = customerId;
        this.points = points;
        this.cartId = cartId;
        this.expiresAt = expiresAt;
        this.status = ReservationStatus.ACTIVE;
    }

    public boolean isExpired() {
        return OffsetDateTime.now().isAfter(expiresAt);
    }

    public boolean isActive() {
        return status == ReservationStatus.ACTIVE && !isExpired();
    }

    public void finalizeReservation() {
        this.status = ReservationStatus.FINALIZED;
        this.finalizedAt = OffsetDateTime.now();
    }

    public void release(String reason) {
        this.status = ReservationStatus.RELEASED;
        this.releasedAt = OffsetDateTime.now();
        this.releaseReason = reason;
    }

    // Getters and setters
    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getCustomerId() {
        return customerId;
    }

    public void setCustomerId(String customerId) {
        this.customerId = customerId;
    }

    public Long getPoints() {
        return points;
    }

    public void setPoints(Long points) {
        this.points = points;
    }

    public String getCartId() {
        return cartId;
    }

    public void setCartId(String cartId) {
        this.cartId = cartId;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(OffsetDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public void setStatus(ReservationStatus status) {
        this.status = status;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public OffsetDateTime getFinalizedAt() {
        return finalizedAt;
    }

    public void setFinalizedAt(OffsetDateTime finalizedAt) {
        this.finalizedAt = finalizedAt;
    }

    public OffsetDateTime getReleasedAt() {
        return releasedAt;
    }

    public void setReleasedAt(OffsetDateTime releasedAt) {
        this.releasedAt = releasedAt;
    }

    public String getReleaseReason() {
        return releaseReason;
    }

    public void setReleaseReason(String releaseReason) {
        this.releaseReason = releaseReason;
    }
}
