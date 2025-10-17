package com.skishop.platform.support.infrastructure.messaging.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Event consumed from Returns Service when an RMA is created.
 * Triggers automatic case creation for product return/defect issues.
 */
public record ReturnRmaCreatedEvent(
    @JsonProperty("eventId") String eventId,
    @JsonProperty("eventType") String eventType,
    @JsonProperty("occurredAt") Instant occurredAt,
    @JsonProperty("rmaId") String rmaId,
    @JsonProperty("orderId") String orderId,
    @JsonProperty("userHash") String userHash,
    @JsonProperty("defectType") String defectType,
    @JsonProperty("reason") String reason,
    @JsonProperty("correlationId") String correlationId
) {
}
