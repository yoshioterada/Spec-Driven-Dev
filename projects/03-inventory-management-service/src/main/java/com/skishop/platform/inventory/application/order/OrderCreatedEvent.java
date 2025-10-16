package com.skishop.platform.inventory.application.order;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@JsonIgnoreProperties(ignoreUnknown = true)
public record OrderCreatedEvent(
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
            List<Line> lines,
            Integer ttlSeconds,
            String idempotencyKey,
            String actorHash,
            String channel) {
        public Optional<String> orderIdOptional() {
            return Optional.ofNullable(orderId);
        }

        public List<Line> lines() {
            return lines != null ? lines : List.of();
        }

        public Optional<Integer> ttlSecondsOptional() {
            return Optional.ofNullable(ttlSeconds);
        }

        public Optional<String> idempotencyKeyOptional() {
            return Optional.ofNullable(idempotencyKey);
        }

        public Optional<String> actorHashOptional() {
            return Optional.ofNullable(actorHash);
        }

        public Optional<String> channelOptional() {
            return Optional.ofNullable(channel);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Line(String sku, String warehouseId, int quantity) {}
}
