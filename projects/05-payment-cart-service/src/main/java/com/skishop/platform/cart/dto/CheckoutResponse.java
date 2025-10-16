package com.skishop.platform.cart.dto;

import java.math.BigDecimal;

/**
 * Response from checkout initiation.
 */
public record CheckoutResponse(
        String checkoutToken,
        String cartId,
        BigDecimal totalAmount,
        String status,
        String message
) {
}
