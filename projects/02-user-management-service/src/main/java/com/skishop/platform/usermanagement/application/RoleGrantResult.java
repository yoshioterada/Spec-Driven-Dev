package com.skishop.platform.usermanagement.application;

import com.skishop.platform.usermanagement.domain.model.RoleAssignmentStatus;
import java.time.OffsetDateTime;

public record RoleGrantResult(
        String assignmentId,
        RoleAssignmentStatus status,
        boolean approvalRequired,
        OffsetDateTime grantedAt,
        OffsetDateTime approvalExpiresAt,
        boolean replayed) {}
