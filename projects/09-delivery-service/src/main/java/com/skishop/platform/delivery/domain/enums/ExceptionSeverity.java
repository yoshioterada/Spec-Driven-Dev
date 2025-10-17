package com.skishop.platform.delivery.domain.enums;

/**
 * Severity levels for shipment exceptions.
 */
public enum ExceptionSeverity {
    CRITICAL,  // Requires immediate action, potential full refund
    HIGH,      // Significant impact, needs escalation
    MEDIUM,    // Moderate impact, standard resolution
    LOW        // Minor impact, minimal compensation
}
