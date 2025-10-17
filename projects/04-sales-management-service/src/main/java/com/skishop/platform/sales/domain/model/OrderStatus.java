package com.skishop.platform.sales.domain.model;

public enum OrderStatus {
    PENDING,
    PAYMENT_PENDING,
    PAYMENT_AUTHORIZED,
    PAYMENT_CAPTURED,    // Payment captured but not yet allocated/fulfilled
    PAYMENT_FAILED,
    INVENTORY_ALLOCATED,
    READY_TO_SHIP,
    PARTIALLY_SHIPPED,
    SHIPPED,
    DELIVERED,
    COMPLETED,
    CANCELLATION_PENDING,
    CANCELED,
    RETURN_PENDING,
    RETURNED
}
