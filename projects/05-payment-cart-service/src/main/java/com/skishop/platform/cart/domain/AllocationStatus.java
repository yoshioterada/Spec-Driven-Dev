package com.skishop.platform.cart.domain;

/**
 * Payment allocation status.
 */
public enum AllocationStatus {
    PENDING,
    AUTHORIZED,
    FAILED,
    CAPTURED,
    VOIDED,
    REFUNDED
}
