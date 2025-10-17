package com.skishop.platform.delivery.api.dto;

import com.skishop.platform.delivery.domain.enums.FulfillmentChannel;
import com.skishop.platform.delivery.domain.enums.ShipmentStatus;
import lombok.Builder;

import java.time.Instant;
import java.util.List;

/**
 * Response DTO for shipment details.
 */
@Builder
public record ShipmentResponse(
    String id,
    String orderId,
    ShipmentStatus status,
    FulfillmentChannel fulfillmentChannel,
    Instant promisedDelivery,
    boolean fraudHold,
    List<PackageItemDto> packages,
    CarrierBookingDto booking,
    PickupWindowDto pickup,
    Instant createdAt,
    Instant updatedAt,
    Integer version
) {}
