package com.skishop.platform.usermanagement.application;

import com.skishop.platform.usermanagement.domain.model.RoleType;
import java.time.OffsetDateTime;
import java.util.Objects;

public record RoleApprovalCommand(
        String idempotencyKey,
        String profileId,
        RoleType role,
        String approverId,
        String approverRole,
        String approvalId,
        OffsetDateTime approvedAt,
        boolean approvedAtProvided,
        String correlationId,
        String traceId) {

    public RoleApprovalCommand {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        Objects.requireNonNull(profileId, "profileId must not be null");
        Objects.requireNonNull(role, "role must not be null");
        Objects.requireNonNull(approverId, "approverId must not be null");
        Objects.requireNonNull(approvedAt, "approvedAt must not be null");
    }
}
