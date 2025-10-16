package com.skishop.platform.usermanagement.application;

import com.skishop.platform.usermanagement.domain.model.RoleType;
import java.time.OffsetDateTime;
import java.util.Objects;

public record RoleRevokeCommand(
        String idempotencyKey,
        String profileId,
        RoleType role,
        String actorId,
        String actorRole,
        String reason,
        OffsetDateTime revokedAt,
        boolean revokedAtProvided,
        String correlationId,
        String traceId) {

    public RoleRevokeCommand {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        Objects.requireNonNull(profileId, "profileId must not be null");
        Objects.requireNonNull(role, "role must not be null");
        Objects.requireNonNull(actorId, "actorId must not be null");
        Objects.requireNonNull(revokedAt, "revokedAt must not be null");
    }
}
