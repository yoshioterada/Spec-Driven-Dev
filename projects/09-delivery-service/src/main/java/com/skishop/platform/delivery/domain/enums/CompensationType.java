package com.skishop.platform.delivery.domain.enums;

/**
 * Types of compensation for shipment exceptions.
 */
public enum CompensationType {
    NONE,            // No compensation required
    FULL_REFUND,     // Full order refund
    PARTIAL_REFUND,  // Partial refund
    RESHIPMENT,      // Reship the order
    STORE_CREDIT,    // Store credit/gift card
    COUPON           // Discount coupon for future purchase
}
