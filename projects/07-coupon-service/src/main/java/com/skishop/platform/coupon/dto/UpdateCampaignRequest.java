package com.skishop.platform.coupon.dto;

import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record UpdateCampaignRequest(
        String name,
        BigDecimal budget,
        Integer maxRedemptions,
        OffsetDateTime startAt,
        OffsetDateTime endAt
) {
}
