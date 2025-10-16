package com.skishop.platform.cart.domain;

/**
 * Saga step enumeration for checkout orchestration.
 */
public enum SagaStep {
    VALIDATING_CART,
    AUTHORIZING_PAYMENT,
    RESERVING_INVENTORY,
    PUBLISHING_CHECKOUT_EVENT,
    COMPLETED,
    FAILED
}
