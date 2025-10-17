package com.skishop.platform.support.domain.valueobject;

/**
 * Visibility level of a case note, determining who can see it.
 */
public enum NoteVisibility {
    /**
     * Visible only to internal staff members.
     */
    INTERNAL,

    /**
     * Visible to the customer who created the case.
     */
    CUSTOMER,

    /**
     * Visible to both internal staff and the customer.
     */
    PUBLIC
}
