package com.skishop.platform.delivery.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;

import java.time.Instant;

/**
 * Request DTO for reserving a pickup slot.
 */
@Builder
public record ReservePickupRequest(
    @NotBlank(message = "Shipment ID is required")
    String shipmentId,
    
    @NotBlank(message = "Location ID is required")
    String locationId,
    
    @NotNull(message = "Pickup time is required")
    Instant pickupTime,
    
    String customerPhone,
    
    String specialInstructions
) {}
