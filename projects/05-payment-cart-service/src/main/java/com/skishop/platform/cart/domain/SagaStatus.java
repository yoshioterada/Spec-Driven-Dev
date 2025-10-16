package com.skishop.platform.cart.domain;

/**
 * Saga status lifecycle.
 */
public enum SagaStatus {
    STARTED,
    IN_PROGRESS,
    COMPLETED,
    FAILED,
    COMPENSATING,
    COMPENSATED
}
