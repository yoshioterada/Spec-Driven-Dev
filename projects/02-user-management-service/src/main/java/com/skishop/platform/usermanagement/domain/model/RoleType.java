package com.skishop.platform.usermanagement.domain.model;

/**
 * RBAC roles managed by the user management service. These values must align with
 * platform-wide authorization policies and Entra ID role claims.
 */
public enum RoleType {
    CUSTOMER,
    STAFF,
    ADMIN,
    SUPPORT;

    public boolean requiresDualApproval() {
        return this == ADMIN || this == SUPPORT;
    }
}
