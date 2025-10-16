package com.skishop.platform.cart.dto;

import com.skishop.platform.cart.domain.CouponStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Cart coupon DTO.
 */
public record CartCouponDto(
        String id,
        String couponCode,
        BigDecimal discountAmount,
        CouponStatus status,
        OffsetDateTime createdAt
) {
}
