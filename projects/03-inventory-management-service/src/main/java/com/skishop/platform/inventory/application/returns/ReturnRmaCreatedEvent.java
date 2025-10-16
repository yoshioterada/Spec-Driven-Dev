package com.skishop.platform.inventory.application.returns;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ReturnRmaCreatedEvent(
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
            String rmaId,
            List<ReturnReservation> reservations,
            String actorHash,
            String reason) {
        public Optional<String> rmaIdOptional() {
            return Optional.ofNullable(rmaId);
        }

        public List<ReturnReservation> reservations() {
            return reservations != null ? reservations : List.of();
        }

        public Optional<String> actorHashOptional() {
            return Optional.ofNullable(actorHash);
        }

        public Optional<String> reasonOptional() {
            return Optional.ofNullable(reason);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ReturnReservation(String reservationId, Integer quantity, Boolean restockEligible) {
        public Optional<Integer> quantityOptional() {
            return Optional.ofNullable(quantity);
        }

        public Optional<Boolean> restockEligibleOptional() {
            return Optional.ofNullable(restockEligible);
        }
    }
}
