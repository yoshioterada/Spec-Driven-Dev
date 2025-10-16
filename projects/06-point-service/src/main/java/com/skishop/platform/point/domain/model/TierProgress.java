package com.skishop.platform.point.domain.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "tier_progress")
public class TierProgress {

    @Id
    @Column(name = "customer_id", nullable = false, length = 26)
    private String customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "current_tier", nullable = false, length = 20)
    private TierLevel currentTier = TierLevel.BRONZE;

    @Column(name = "lifetime_spend", precision = 19, scale = 2, nullable = false)
    private BigDecimal lifetimeSpend = BigDecimal.ZERO;

    @Column(name = "annual_spend", precision = 19, scale = 2, nullable = false)
    private BigDecimal annualSpend = BigDecimal.ZERO;

    @Column(name = "points_earned_ytd", nullable = false)
    private Long pointsEarnedYtd = 0L;

    @Column(name = "last_tier_evaluation", nullable = false)
    private OffsetDateTime lastTierEvaluation;

    @Column(name = "tier_since", nullable = false)
    private OffsetDateTime tierSince;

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
        this.lastTierEvaluation = OffsetDateTime.now();
        this.tierSince = OffsetDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = OffsetDateTime.now();
    }

    public TierProgress() {
    }

    public TierProgress(String customerId) {
        this.customerId = customerId;
        this.currentTier = TierLevel.BRONZE;
        this.lifetimeSpend = BigDecimal.ZERO;
        this.annualSpend = BigDecimal.ZERO;
        this.pointsEarnedYtd = 0L;
    }

    public void updateTier(TierLevel newTier) {
        if (this.currentTier != newTier) {
            this.currentTier = newTier;
            this.tierSince = OffsetDateTime.now();
        }
        this.lastTierEvaluation = OffsetDateTime.now();
    }

    public void addSpend(BigDecimal amount) {
        this.lifetimeSpend = this.lifetimeSpend.add(amount);
        this.annualSpend = this.annualSpend.add(amount);
    }

    public void addPointsEarned(Long points) {
        this.pointsEarnedYtd += points;
    }

    public void resetAnnualMetrics() {
        this.annualSpend = BigDecimal.ZERO;
        this.pointsEarnedYtd = 0L;
    }

    // Getters and setters
    public String getCustomerId() {
        return customerId;
    }

    public void setCustomerId(String customerId) {
        this.customerId = customerId;
    }

    public TierLevel getCurrentTier() {
        return currentTier;
    }

    public void setCurrentTier(TierLevel currentTier) {
        this.currentTier = currentTier;
    }

    public BigDecimal getLifetimeSpend() {
        return lifetimeSpend;
    }

    public void setLifetimeSpend(BigDecimal lifetimeSpend) {
        this.lifetimeSpend = lifetimeSpend;
    }

    public BigDecimal getAnnualSpend() {
        return annualSpend;
    }

    public void setAnnualSpend(BigDecimal annualSpend) {
        this.annualSpend = annualSpend;
    }

    public Long getPointsEarnedYtd() {
        return pointsEarnedYtd;
    }

    public void setPointsEarnedYtd(Long pointsEarnedYtd) {
        this.pointsEarnedYtd = pointsEarnedYtd;
    }

    public OffsetDateTime getLastTierEvaluation() {
        return lastTierEvaluation;
    }

    public void setLastTierEvaluation(OffsetDateTime lastTierEvaluation) {
        this.lastTierEvaluation = lastTierEvaluation;
    }

    public OffsetDateTime getTierSince() {
        return tierSince;
    }

    public void setTierSince(OffsetDateTime tierSince) {
        this.tierSince = tierSince;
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
}
