package com.skishop.platform.usermanagement.application;

import com.skishop.platform.usermanagement.domain.model.RoleType;
import java.time.OffsetDateTime;
import java.util.Objects;

public record RoleGrantCommand(
        String idempotencyKey,
        String profileId,
        RoleType role,
        String requestedBy,
        String requestedByRole,
        OffsetDateTime requestedAt,
        OffsetDateTime approvalExpiresAt,
        String comment,
    boolean forceApproval,
        String correlationId,
        String traceId) {

    public RoleGrantCommand {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        Objects.requireNonNull(profileId, "profileId must not be null");
        Objects.requireNonNull(role, "role must not be null");
        Objects.requireNonNull(requestedBy, "requestedBy must not be null");
        Objects.requireNonNull(requestedAt, "requestedAt must not be null");
    }
}
