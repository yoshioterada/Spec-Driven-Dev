package com.skishop.platform.delivery.api.dto;

import lombok.Builder;

import java.time.Instant;

/**
 * DTO for pickup preference.
 */
@Builder
public record PickupPreferenceDto(
    String locationId,
    Instant preferredStartTime,
    Instant preferredEndTime
) {}
