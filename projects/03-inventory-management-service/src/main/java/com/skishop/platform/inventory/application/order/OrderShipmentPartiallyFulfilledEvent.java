package com.skishop.platform.inventory.application.order;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@JsonIgnoreProperties(ignoreUnknown = true)
public record OrderShipmentPartiallyFulfilledEvent(
        String id,
        String type,
        OffsetDateTime occurredAt,
        String producer,
        String correlationId,
        String traceId,
        String schemaVersion,
        Payload data) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Payload(String orderId, List<ShipmentReservation> reservations, String actorHash) {
        public Optional<String> orderIdOptional() {
            return Optional.ofNullable(orderId);
        }

        public List<ShipmentReservation> reservations() {
            return reservations != null ? reservations : List.of();
        }

        public Optional<String> actorHashOptional() {
            return Optional.ofNullable(actorHash);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ShipmentReservation(String reservationId, Integer shippedQuantity) {
        public Optional<Integer> shippedQuantityOptional() {
            return Optional.ofNullable(shippedQuantity);
        }
    }
}
