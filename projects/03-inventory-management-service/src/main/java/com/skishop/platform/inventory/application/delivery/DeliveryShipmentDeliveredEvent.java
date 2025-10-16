package com.skishop.platform.inventory.application.delivery;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@JsonIgnoreProperties(ignoreUnknown = true)
public record DeliveryShipmentDeliveredEvent(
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
            String shipmentId,
            List<DeliveredReservation> reservations,
            String actorHash) {
        public Optional<String> shipmentIdOptional() {
            return Optional.ofNullable(shipmentId);
        }

        public List<DeliveredReservation> reservations() {
            return reservations != null ? reservations : List.of();
        }

        public Optional<String> actorHashOptional() {
            return Optional.ofNullable(actorHash);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DeliveredReservation(String reservationId, Integer deliveredQuantity) {
        public Optional<Integer> deliveredQuantityOptional() {
            return Optional.ofNullable(deliveredQuantity);
        }
    }
}
