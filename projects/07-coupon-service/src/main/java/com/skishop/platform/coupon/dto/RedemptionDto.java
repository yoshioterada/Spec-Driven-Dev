package com.skishop.platform.coupon.dto;

import com.skishop.platform.coupon.domain.RedemptionStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record RedemptionDto(
        String id,
        String couponId,
        String orderId,
        String customerId,
        BigDecimal discountValue,
        RedemptionStatus status,
        OffsetDateTime redeemedAt
) {
}
