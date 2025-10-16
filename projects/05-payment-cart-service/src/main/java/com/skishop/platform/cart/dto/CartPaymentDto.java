package com.skishop.platform.cart.dto;

import com.skishop.platform.cart.domain.PaymentMethod;
import com.skishop.platform.cart.domain.PaymentStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Cart payment DTO.
 */
public record CartPaymentDto(
        String id,
        String paymentIntentId,
        PaymentMethod method,
        BigDecimal amount,
        PaymentStatus status,
        OffsetDateTime authorizedAt,
        OffsetDateTime createdAt
) {
}
