package com.skishop.platform.support.infrastructure.messaging.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Event consumed from Delivery Service when a shipment exception occurs.
 * Triggers automatic case creation for delivery issues.
 */
public record FulfillmentShipmentExceptionEvent(
    @JsonProperty("eventId") String eventId,
    @JsonProperty("eventType") String eventType,
    @JsonProperty("occurredAt") Instant occurredAt,
    @JsonProperty("shipmentId") String shipmentId,
    @JsonProperty("orderId") String orderId,
    @JsonProperty("userHash") String userHash,
    @JsonProperty("exceptionType") String exceptionType,
    @JsonProperty("exceptionDescription") String exceptionDescription,
    @JsonProperty("carrierName") String carrierName,
    @JsonProperty("etaDelta") String etaDelta,
    @JsonProperty("correlationId") String correlationId
) {
}
