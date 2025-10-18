package com.skishop.platform.delivery.domain.enums;

/**
 * Fulfillment channel enum for different delivery methods.
 */
public enum FulfillmentChannel {
    /**
     * Standard home delivery via carrier
     */
    SHIP_TO_HOME,
    
    /**
     * In-store pickup at physical location
     */
    STORE_PICKUP,
    
    /**
     * Locker pickup at automated locker
     */
    LOCKER_PICKUP,
    
    /**
     * Special handling for ski tuning/rental
     */
    TUNING_DROP_OFF
}
