package com.skishop.platform.usermanagement.application;

import com.skishop.platform.usermanagement.domain.model.RoleType;

public class RoleAssignmentNotFoundException extends RuntimeException {

    private final String profileId;
    private final RoleType role;

    public RoleAssignmentNotFoundException(String profileId, RoleType role) {
        super("Role assignment not found for profile %s and role %s".formatted(profileId, role));
        this.profileId = profileId;
        this.role = role;
    }

    public String getProfileId() {
        return profileId;
    }

    public RoleType getRole() {
        return role;
    }
}
