package com.skishop.platform.delivery.api.dto;

import lombok.Builder;

import java.time.Instant;

/**
 * DTO for pickup window information.
 */
@Builder
public record PickupWindowDto(
    String id,
    String locationId,
    Instant startAt,
    Instant endAt,
    int reservedSlots
) {}
