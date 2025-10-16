package com.skishop.platform.usermanagement.application;

import com.skishop.platform.usermanagement.domain.model.ProfilePreferenceKey;
import java.util.Objects;

public record DeletePreferenceCommand(
        String idempotencyKey,
        ProfilePreferenceKey key,
        String actorId,
        String source,
        String correlationId,
        String traceId) {
    public DeletePreferenceCommand {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        if (actorId == null || actorId.isBlank()) {
            throw new IllegalArgumentException("actorId must be provided");
        }
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("source must be provided");
        }
    }
}
