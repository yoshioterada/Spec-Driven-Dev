package com.skishop.platform.delivery.domain.enums;

/**
 * Pickup status enum representing the pickup lifecycle.
 */
public enum PickupStatus {
    /**
     * Pickup slot has been reserved
     */
    RESERVED,
    
    /**
     * Customer has checked in
     */
    CHECKED_IN,
    
    /**
     * Pickup completed successfully
     */
    COMPLETED,
    
    /**
     * Pickup cancelled
     */
    CANCELLED,
    
    /**
     * Pickup expired (not picked up within time window)
     */
    EXPIRED
}
