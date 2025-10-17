package com.skishop.platform.coupon.dto;

import com.skishop.platform.coupon.domain.CouponType;
import com.skishop.platform.coupon.domain.DiscountType;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record IssueCouponRequest(
    @NotBlank(message = "Campaign ID is required")
    String campaignId,

    @NotNull(message = "Coupon type is required")
    CouponType type,

    DiscountType discountType,

    @DecimalMin(value = "0.0", message = "Discount value must be positive")
    BigDecimal discountValue,

    BigDecimal minPurchaseAmount,

    BigDecimal maxDiscountAmount,

    @NotNull(message = "Expiration date is required")
    OffsetDateTime expiresAt,

    String customerId,

    String metadata
) {
}
