package com.skishop.platform.coupon.dto;

import com.skishop.platform.coupon.domain.CouponStatus;
import com.skishop.platform.coupon.domain.CouponType;
import com.skishop.platform.coupon.domain.DiscountType;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record CouponDto(
    String id,
    String campaignId,
    String code,
    CouponType type,
    CouponStatus status,
    DiscountType discountType,
    BigDecimal discountValue,
    BigDecimal minPurchaseAmount,
    BigDecimal maxDiscountAmount,
    OffsetDateTime issuedAt,
    OffsetDateTime expiresAt,
    String metadata,
    OffsetDateTime createdAt
) {
}
