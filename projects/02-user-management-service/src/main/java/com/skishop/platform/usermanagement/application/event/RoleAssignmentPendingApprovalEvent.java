package com.skishop.platform.usermanagement.application.event;

import java.time.OffsetDateTime;

public record RoleAssignmentPendingApprovalEvent(
        String assignmentId,
        String profileId,
        String role,
        String requestedBy,
        String requestedByRole,
        OffsetDateTime requestedAt,
        OffsetDateTime approvalExpiresAt,
        String approvalId) {}
