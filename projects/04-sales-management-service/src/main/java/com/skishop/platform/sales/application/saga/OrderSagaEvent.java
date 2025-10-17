package com.skishop.platform.sales.application.saga;

/**
 * Order saga events that trigger state transitions.
 * Based on the specification's event-driven saga orchestration design.
 */
public enum OrderSagaEvent {
    CHECKOUT_INITIATED,
    PAYMENT_AUTHORIZED,
    PAYMENT_FAILED,
    INVENTORY_CONFIRMED,
    INVENTORY_FAILED,
    SHIPMENT_CREATED,
    DELIVERY_COMPLETED,
    CANCEL_REQUESTED,
    COMPENSATION_TRIGGERED
}
