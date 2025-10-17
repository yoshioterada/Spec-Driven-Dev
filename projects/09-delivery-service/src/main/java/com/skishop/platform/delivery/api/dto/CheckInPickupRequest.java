package com.skishop.platform.delivery.api.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Builder;

/**
 * Request DTO for checking in to a pickup.
 */
@Builder
public record CheckInPickupRequest(
    @NotBlank(message = "QR code is required")
    String qrCode,
    
    String notes
) {}
