package com.skishop.platform.delivery.api.dto;

import lombok.Builder;

import java.time.Instant;

/**
 * Response DTO for pickup operations.
 */
@Builder
public record PickupResponse(
    String id,
    String shipmentId,
    String locationId,
    String locationType,
    Instant pickupTime,
    String status,
    String qrCode,
    String customerPhone,
    Instant reservedAt,
    Instant checkedInAt,
    Instant completedAt
) {}
