package com.skishop.platform.usermanagement.domain.model;

public enum RoleApprovalStatus {
    PENDING,
    APPROVED,
    REJECTED,
    EXPIRED;

    public boolean isDecided() {
        return this == APPROVED || this == REJECTED || this == EXPIRED;
    }
}
