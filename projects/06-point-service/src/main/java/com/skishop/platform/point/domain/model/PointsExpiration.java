package com.skishop.platform.point.domain.model;

import jakarta.persistence.*;
import java.time.OffsetDateTime;

@Entity
@Table(name = "points_expiration", indexes = {
    @Index(name = "idx_expiration_customer", columnList = "customer_id"),
    @Index(name = "idx_expiration_date", columnList = "expires_at, status")
})
public class PointsExpiration {

    @Id
    @Column(name = "id", nullable = false, length = 26)
    private String id;

    @Column(name = "customer_id", nullable = false, length = 26)
    private String customerId;

    @Column(name = "journal_id", nullable = false, length = 26)
    private String journalId;

    @Column(name = "points", nullable = false)
    private Long points;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ExpirationStatus status = ExpirationStatus.PENDING;

    @Column(name = "notified_at")
    private OffsetDateTime notifiedAt;

    @Column(name = "expired_at")
    private OffsetDateTime expiredAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = OffsetDateTime.now();
    }

    public PointsExpiration() {
    }

    public PointsExpiration(String id, String customerId, String journalId, Long points, OffsetDateTime expiresAt) {
        this.id = id;
        this.customerId = customerId;
        this.journalId = journalId;
        this.points = points;
        this.expiresAt = expiresAt;
        this.status = ExpirationStatus.PENDING;
    }

    public void markNotified() {
        this.notifiedAt = OffsetDateTime.now();
    }

    public void markExpired() {
        this.status = ExpirationStatus.EXPIRED;
        this.expiredAt = OffsetDateTime.now();
    }

    public void markUsed() {
        this.status = ExpirationStatus.USED;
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

    public String getJournalId() {
        return journalId;
    }

    public void setJournalId(String journalId) {
        this.journalId = journalId;
    }

    public Long getPoints() {
        return points;
    }

    public void setPoints(Long points) {
        this.points = points;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(OffsetDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public ExpirationStatus getStatus() {
        return status;
    }

    public void setStatus(ExpirationStatus status) {
        this.status = status;
    }

    public OffsetDateTime getNotifiedAt() {
        return notifiedAt;
    }

    public void setNotifiedAt(OffsetDateTime notifiedAt) {
        this.notifiedAt = notifiedAt;
    }

    public OffsetDateTime getExpiredAt() {
        return expiredAt;
    }

    public void setExpiredAt(OffsetDateTime expiredAt) {
        this.expiredAt = expiredAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
