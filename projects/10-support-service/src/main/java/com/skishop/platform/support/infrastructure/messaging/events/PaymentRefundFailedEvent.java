package com.skishop.platform.support.infrastructure.messaging.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Event consumed from Payment Service when a refund fails.
 * Triggers case escalation for finance team intervention.
 */
public record PaymentRefundFailedEvent(
    @JsonProperty("eventId") String eventId,
    @JsonProperty("eventType") String eventType,
    @JsonProperty("occurredAt") Instant occurredAt,
    @JsonProperty("paymentIntentId") String paymentIntentId,
    @JsonProperty("orderId") String orderId,
    @JsonProperty("userHash") String userHash,
    @JsonProperty("failureReason") String failureReason,
    @JsonProperty("retryWindow") String retryWindow,
    @JsonProperty("correlationId") String correlationId
) {
}
