package com.skishop.platform.delivery.domain.enums;

/**
 * Types of shipment exceptions that can occur during fulfillment.
 */
public enum ExceptionType {
    DAMAGED,           // Package damaged in transit
    LOST,              // Package lost by carrier
    DELAYED,           // Delivery delayed beyond promised date
    DELIVERY_FAILED,   // Delivery attempt failed
    ADDRESS_ISSUE,     // Invalid or incomplete address
    CUSTOMS_HOLD,      // Held at customs
    WEATHER_DELAY,     // Weather-related delay
    CARRIER_ERROR      // Carrier system or process error
}
