package com.skishop.platform.sales.domain.event.inbound;

import java.math.BigDecimal;

/**
 * Event received when payment is captured.
 * Spec: §2.3.1 - Payment.Payment.Captured
 */
public record PaymentCapturedEvent(
    String paymentIntentId,
    BigDecimal capturedAmount,
    BigDecimal fees,
    String currency,
    String occurredAt
) {
}
