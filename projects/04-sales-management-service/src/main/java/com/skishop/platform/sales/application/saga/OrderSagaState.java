package com.skishop.platform.sales.application.saga;

/**
 * Order saga states as defined in the specification.
 * Represents the lifecycle stages of an order through the saga workflow.
 */
public enum OrderSagaState {
    INIT,
    WAITING_FOR_PAYMENT,
    WAITING_FOR_INVENTORY,
    FULFILLING,
    COMPLETED,
    CANCELLED,
    FAILED
}
