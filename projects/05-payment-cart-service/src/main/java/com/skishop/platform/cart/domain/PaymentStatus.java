package com.skishop.platform.cart.domain;

/**
 * Payment status lifecycle.
 */
public enum PaymentStatus {
    PENDING,
    AUTHORIZED,
    AUTHORIZATION_FAILED,
    CAPTURED,
    CAPTURE_FAILED,
    VOIDED,
    REFUNDED
}
