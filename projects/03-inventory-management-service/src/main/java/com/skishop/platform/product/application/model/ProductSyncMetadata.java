package com.skishop.platform.product.application.model;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;

public record ProductSyncMetadata(
        String sourceSystem,
        String ingestChannel,
        String eventId,
        String traceId,
        String correlationId,
        OffsetDateTime receivedAt) {

    public ProductSyncMetadata {
        Objects.requireNonNull(sourceSystem, "sourceSystem must not be null");
        Objects.requireNonNull(ingestChannel, "ingestChannel must not be null");
    }

    public Optional<String> eventIdOptional() {
        return Optional.ofNullable(eventId);
    }

    public Optional<String> traceIdOptional() {
        return Optional.ofNullable(traceId);
    }

    public Optional<String> correlationIdOptional() {
        return Optional.ofNullable(correlationId);
    }

    public OffsetDateTime receivedAtOrNow(Clock clock) {
        return receivedAt != null ? receivedAt : OffsetDateTime.now(clock);
    }
}
