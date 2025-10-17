package com.skishop.platform.coupon.dto;

import com.skishop.platform.coupon.domain.CampaignType;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record CreateCampaignRequest(
    @NotBlank(message = "Campaign name is required")
    @Size(max = 255, message = "Campaign name must not exceed 255 characters")
    String name,

    @NotNull(message = "Campaign type is required")
    CampaignType type,

    @NotNull(message = "Start date is required")
    OffsetDateTime startAt,

    @NotNull(message = "End date is required")
    OffsetDateTime endAt,

    @DecimalMin(value = "0.0", inclusive = false, message = "Budget must be greater than 0")
    BigDecimal budget,

    @Min(value = 1, message = "Max redemptions must be at least 1")
    Integer maxRedemptions,

    @Size(max = 1000, message = "Description must not exceed 1000 characters")
    String description
) {
}
