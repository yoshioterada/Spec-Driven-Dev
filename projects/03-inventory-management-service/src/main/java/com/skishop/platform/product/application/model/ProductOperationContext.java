package com.skishop.platform.product.application.model;

import java.util.Optional;

public record ProductOperationContext(
        Optional<String> correlationId,
        Optional<String> traceId,
        Optional<String> actorHash,
        Optional<String> idempotencyKey,
        Optional<Long> expectedVersion) {

    public ProductOperationContext {
        correlationId = correlationId == null ? Optional.empty() : correlationId;
        traceId = traceId == null ? Optional.empty() : traceId;
        actorHash = actorHash == null ? Optional.empty() : actorHash;
        idempotencyKey = idempotencyKey == null ? Optional.empty() : idempotencyKey;
        expectedVersion = expectedVersion == null ? Optional.empty() : expectedVersion;
    }
}
