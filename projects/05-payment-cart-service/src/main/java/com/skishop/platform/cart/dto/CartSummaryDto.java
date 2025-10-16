package com.skishop.platform.cart.dto;

import com.skishop.platform.cart.domain.CartStatus;
import com.skishop.platform.cart.domain.Channel;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Cart summary DTO for list and simple responses.
 */
public record CartSummaryDto(
        String id,
        String userId,
        Channel channel,
        CartStatus status,
        BigDecimal merchandiseTotal,
        BigDecimal discountTotal,
        BigDecimal taxTotal,
        BigDecimal payableTotal,
        Integer itemCount,
        Integer version,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
