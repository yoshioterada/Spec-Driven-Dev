package com.skishop.platform.delivery.api.dto;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * DTO for carrier booking information.
 */
@Builder
public record CarrierBookingDto(
    String id,
    String carrierCode,
    String trackingNumber,
    BigDecimal cost,
    Instant labelIssuedAt,
    Instant handoffAt
) {}
