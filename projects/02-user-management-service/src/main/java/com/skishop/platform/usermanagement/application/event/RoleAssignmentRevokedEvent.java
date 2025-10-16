package com.skishop.platform.usermanagement.application.event;

import java.time.OffsetDateTime;

public record RoleAssignmentRevokedEvent(
        String assignmentId,
        String profileId,
        String role,
        String revokedBy,
        OffsetDateTime revokedAt,
        String reason,
        long version) {}
