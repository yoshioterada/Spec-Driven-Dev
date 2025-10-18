package com.skishop.platform.delivery.domain.enums;

/**
 * Shipment status enum representing the lifecycle stages of a shipment.
 */
public enum ShipmentStatus {
    /**
     * Shipment has been created but not yet assigned to a carrier
     */
    CREATED,
    
    /**
     * Shipment is ready for carrier label generation
     */
    READY_FOR_LABEL,
    
    /**
     * Carrier label has been generated
     */
    LABEL_GENERATED,
    
    /**
     * Items have been picked from warehouse
     */
    PICKED,
    
    /**
     * Shipment is in transit with carrier
     */
    IN_TRANSIT,
    
    /**
     * Shipment is out for delivery to customer
     */
    OUT_FOR_DELIVERY,
    
    /**
     * Shipment has been delivered successfully
     */
    DELIVERED,
    
    /**
     * Shipment encountered an exception
     */
    EXCEPTION,
    
    /**
     * Shipment has been cancelled
     */
    CANCELLED,
    
    /**
     * Shipment is on hold (fraud, investigation, etc.)
     */
    ON_HOLD
}
