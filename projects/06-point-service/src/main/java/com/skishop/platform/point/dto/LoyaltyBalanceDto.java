package com.skishop.platform.point.dto;

import com.skishop.platform.point.domain.model.TierLevel;

import java.io.Serializable;
import java.time.OffsetDateTime;

public class LoyaltyBalanceDto implements Serializable {
    private static final long serialVersionUID = 1L;
    
    private String customerId;
    private Long availablePoints;
    private Long reservedPoints;
    private TierLevel tier;
    private OffsetDateTime updatedAt;

    public LoyaltyBalanceDto() {
    }

    public LoyaltyBalanceDto(String customerId, Long availablePoints, Long reservedPoints, TierLevel tier, OffsetDateTime updatedAt) {
        this.customerId = customerId;
        this.availablePoints = availablePoints;
        this.reservedPoints = reservedPoints;
        this.tier = tier;
        this.updatedAt = updatedAt;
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
}
