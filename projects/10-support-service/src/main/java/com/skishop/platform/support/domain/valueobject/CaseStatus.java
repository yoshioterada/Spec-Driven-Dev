package com.skishop.platform.support.domain.valueobject;

/**
 * Current status of a support case in its lifecycle.
 */
public enum CaseStatus {
    /**
     * Case has been created but not yet assigned.
     */
    OPEN,

    /**
     * Case has been assigned and is being actively worked on.
     */
    IN_PROGRESS,

    /**
     * Case has been escalated to a higher tier or specialist team.
     */
    ESCALATED,

    /**
     * Case issue has been resolved but not yet closed.
     */
    RESOLVED,

    /**
     * Case has been closed and no further action is required.
     */
    CLOSED
}
