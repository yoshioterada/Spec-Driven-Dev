package com.skishop.platform.cart.gateway;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Payment authorization response.
 */
public record PaymentAuthorizationResponse(
    String paymentIntentId,
    boolean authorized,
    BigDecimal authorizedAmount,
    String currency,
    OffsetDateTime expiresAt,
    String errorCode,
    String errorMessage
) {
    public static PaymentAuthorizationResponse success(
            String paymentIntentId, 
            BigDecimal authorizedAmount,
            String currency,
            OffsetDateTime expiresAt) {
        return new PaymentAuthorizationResponse(
            paymentIntentId, true, authorizedAmount, currency, expiresAt, null, null);
    }
    
    public static PaymentAuthorizationResponse failure(String errorCode, String errorMessage) {
        return new PaymentAuthorizationResponse(
            null, false, null, null, null, errorCode, errorMessage);
    }
}
