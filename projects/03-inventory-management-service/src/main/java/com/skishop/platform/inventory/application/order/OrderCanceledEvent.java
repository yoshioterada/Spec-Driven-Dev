package com.skishop.platform.inventory.application.order;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@JsonIgnoreProperties(ignoreUnknown = true)
public record OrderCanceledEvent(
        String id,
        String type,
        OffsetDateTime occurredAt,
        String producer,
        String correlationId,
        String traceId,
        String schemaVersion,
        Payload data) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Payload(
            String orderId,
            List<String> reservationIds,
            String reason,
            String actorHash) {
        public Optional<String> orderIdOptional() {
            return Optional.ofNullable(orderId);
        }

        public List<String> reservationIds() {
            return reservationIds != null ? reservationIds : List.of();
        }

        public Optional<String> reasonOptional() {
            return Optional.ofNullable(reason);
        }

        public Optional<String> actorHashOptional() {
            return Optional.ofNullable(actorHash);
        }
    }
}
