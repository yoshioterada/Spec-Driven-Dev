package com.skishop.platform.support.infrastructure.messaging.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Event consumed from Returns Service when an RMA is approved.
 * Triggers case closure or status update.
 */
public record ReturnRmaApprovedEvent(
    @JsonProperty("eventId") String eventId,
    @JsonProperty("eventType") String eventType,
    @JsonProperty("occurredAt") Instant occurredAt,
    @JsonProperty("rmaId") String rmaId,
    @JsonProperty("approvalOutcome") String approvalOutcome,
    @JsonProperty("compensationPlan") String compensationPlan,
    @JsonProperty("correlationId") String correlationId
) {
}
