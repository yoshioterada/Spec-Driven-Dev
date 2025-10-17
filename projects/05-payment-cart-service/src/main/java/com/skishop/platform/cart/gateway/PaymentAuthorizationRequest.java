package com.skishop.platform.cart.gateway;

import java.math.BigDecimal;

/**
 * Payment authorization request.
 */
public record PaymentAuthorizationRequest(
    String cartId,
    BigDecimal amount,
    String currency,
    String paymentMethod,
    String paymentToken,
    String correlationId
) {}
