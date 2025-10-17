package com.skishop.platform.point.dto;

import com.skishop.platform.point.domain.model.TierLevel;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public class TierProgressDto {
    private String customerId;
    private TierLevel currentTier;
    private BigDecimal lifetimeSpend;
    private BigDecimal annualSpend;
    private Long pointsEarnedYtd;
    private OffsetDateTime tierSince;
    private OffsetDateTime lastTierEvaluation;

    public TierProgressDto() {
    }

    public TierProgressDto(String customerId, TierLevel currentTier, BigDecimal lifetimeSpend, 
                           BigDecimal annualSpend, Long pointsEarnedYtd, OffsetDateTime tierSince, 
                           OffsetDateTime lastTierEvaluation) {
        this.customerId = customerId;
        this.currentTier = currentTier;
        this.lifetimeSpend = lifetimeSpend;
        this.annualSpend = annualSpend;
        this.pointsEarnedYtd = pointsEarnedYtd;
        this.tierSince = tierSince;
        this.lastTierEvaluation = lastTierEvaluation;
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

    public OffsetDateTime getTierSince() {
        return tierSince;
    }

    public void setTierSince(OffsetDateTime tierSince) {
        this.tierSince = tierSince;
    }

    public OffsetDateTime getLastTierEvaluation() {
        return lastTierEvaluation;
    }

    public void setLastTierEvaluation(OffsetDateTime lastTierEvaluation) {
        this.lastTierEvaluation = lastTierEvaluation;
    }
}
