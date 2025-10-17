package com.skishop.platform.delivery.api.dto;

import com.skishop.platform.delivery.domain.enums.FulfillmentChannel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;

import java.time.Instant;
import java.util.List;

/**
 * Request DTO for creating a shipment.
 */
@Builder
public record CreateShipmentRequest(
    @NotBlank(message = "Order ID is required")
    String orderId,
    
    @NotNull(message = "Fulfillment channel is required")
    FulfillmentChannel fulfillmentChannel,
    
    @NotEmpty(message = "At least one package item is required")
    List<PackageItemDto> packages,
    
    Instant promisedDelivery,
    
    PickupPreferenceDto pickupPreference,
    
    String metadata
) {}
