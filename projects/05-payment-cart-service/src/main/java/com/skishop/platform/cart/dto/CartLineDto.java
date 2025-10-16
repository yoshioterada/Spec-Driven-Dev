package com.skishop.platform.cart.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Cart line item DTO.
 */
public record CartLineDto(
        String id,
        String sku,
        Integer quantity,
        BigDecimal unitPrice,
        BigDecimal extendedPrice,
        String reservationId,
        Map<String, String> attributes,
        OffsetDateTime createdAt
) {
}
