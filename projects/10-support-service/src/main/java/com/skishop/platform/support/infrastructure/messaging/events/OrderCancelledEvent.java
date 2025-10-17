package com.skishop.platform.support.infrastructure.messaging.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Event consumed from Sales Service when an order is cancelled.
 * May trigger case creation if cancellation is due to support issues.
 */
public record OrderCancelledEvent(
    @JsonProperty("eventId") String eventId,
    @JsonProperty("eventType") String eventType,
    @JsonProperty("occurredAt") Instant occurredAt,
    @JsonProperty("orderId") String orderId,
    @JsonProperty("userHash") String userHash,
    @JsonProperty("cancellationReason") String cancellationReason,
    @JsonProperty("compensationHints") String compensationHints,
    @JsonProperty("correlationId") String correlationId
) {
}
