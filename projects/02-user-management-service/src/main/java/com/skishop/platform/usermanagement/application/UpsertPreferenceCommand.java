package com.skishop.platform.usermanagement.application;

import com.skishop.platform.usermanagement.domain.model.ProfilePreferenceClassification;
import com.skishop.platform.usermanagement.domain.model.ProfilePreferenceKey;

public record UpsertPreferenceCommand(
        ProfilePreferenceKey key,
        String value,
        String source,
        ProfilePreferenceClassification classification,
        String actorId,
        String correlationId,
        String traceId) {
    public UpsertPreferenceCommand {
        if (actorId == null || actorId.isBlank()) {
            throw new IllegalArgumentException("actorId must be provided");
        }
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("source must be provided");
        }
    }
}
