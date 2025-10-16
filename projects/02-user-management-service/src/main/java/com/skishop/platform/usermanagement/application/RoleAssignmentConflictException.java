package com.skishop.platform.usermanagement.application;

import com.skishop.platform.usermanagement.domain.model.RoleType;

public class RoleAssignmentConflictException extends RuntimeException {

    private final String profileId;
    private final RoleType role;
    private final String reason;

    public RoleAssignmentConflictException(String profileId, RoleType role, String reason, String message) {
        super(message);
        this.profileId = profileId;
        this.role = role;
        this.reason = reason;
    }

    public String getProfileId() {
        return profileId;
    }

    public RoleType getRole() {
        return role;
    }

    public String getReason() {
        return reason;
    }
}
