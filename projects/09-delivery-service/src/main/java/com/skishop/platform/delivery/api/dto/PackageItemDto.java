package com.skishop.platform.delivery.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Builder;

/**
 * DTO for package item within a shipment.
 */
@Builder
public record PackageItemDto(
    @NotBlank(message = "SKU is required")
    String sku,
    
    @Positive(message = "Quantity must be positive")
    int quantity,
    
    String handlingNotes
) {}
