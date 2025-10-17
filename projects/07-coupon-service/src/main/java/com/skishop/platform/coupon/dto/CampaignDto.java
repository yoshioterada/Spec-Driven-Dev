package com.skishop.platform.coupon.dto;

import com.skishop.platform.coupon.domain.CampaignStatus;
import com.skishop.platform.coupon.domain.CampaignType;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record CampaignDto(
    String id,
    String name,
    CampaignType type,
    CampaignStatus status,
    OffsetDateTime startAt,
    OffsetDateTime endAt,
    BigDecimal budget,
    BigDecimal budgetConsumed,
    Integer maxRedemptions,
    Integer currentRedemptions,
    String description,
    String createdBy,
    OffsetDateTime createdAt,
    String updatedBy,
    OffsetDateTime updatedAt
) {
}
