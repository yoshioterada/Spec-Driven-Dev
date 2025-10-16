package com.skishop.platform.usermanagement.domain.model;

public enum RoleAssignmentStatus {
    PENDING_APPROVAL,
    ACTIVE,
    REVOKED;

    public boolean isTerminal() {
        return this == ACTIVE || this == REVOKED;
    }
}
