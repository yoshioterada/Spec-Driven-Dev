package com.skishop.platform.usermanagement.application.event;

import java.time.OffsetDateTime;

public record RoleAssignmentGrantedEvent(
        String assignmentId,
        String profileId,
        String role,
        String grantedBy,
        OffsetDateTime grantedAt,
        long version) {}
