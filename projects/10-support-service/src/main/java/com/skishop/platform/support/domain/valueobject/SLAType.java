package com.skishop.platform.support.domain.valueobject;

/**
 * Type of SLA timer associated with a support case.
 */
public enum SLAType {
    /**
     * Time within which the first response must be sent to the customer.
     */
    RESPONSE,

    /**
     * Time within which the case must be fully resolved.
     */
    RESOLUTION
}
