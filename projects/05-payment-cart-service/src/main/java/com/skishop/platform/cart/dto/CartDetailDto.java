package com.skishop.platform.cart.dto;

import com.skishop.platform.cart.domain.CartStatus;
import com.skishop.platform.cart.domain.Channel;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Detailed cart DTO with line items, coupons, and payments.
 */
public record CartDetailDto(
        String id,
        String userId,
        Channel channel,
        CartStatus status,
        BigDecimal merchandiseTotal,
        BigDecimal discountTotal,
        BigDecimal taxTotal,
        BigDecimal payableTotal,
        Integer version,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        List<CartLineDto> lines,
        List<CartCouponDto> coupons,
        List<CartPaymentDto> payments
) {
}
