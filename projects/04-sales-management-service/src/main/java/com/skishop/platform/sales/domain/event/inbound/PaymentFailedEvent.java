package com.skishop.platform.sales.domain.event.inbound;

/**
 * Event received when payment fails.
 * Spec: §2.3.1 - Payment.Payment.Failed
 */
public record PaymentFailedEvent(
    String paymentIntentId,
    String reason,
    String occurredAt
) {
}
