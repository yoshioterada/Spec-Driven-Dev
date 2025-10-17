package com.skishop.platform.delivery.api.dto;

import com.skishop.platform.delivery.domain.enums.CompensationType;
import com.skishop.platform.delivery.domain.enums.ExceptionSeverity;
import com.skishop.platform.delivery.domain.enums.ExceptionType;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Response DTO for shipment exception details.
 */
public record ShipmentExceptionResponse(
        String id,
        String shipmentId,
        ExceptionType exceptionType,
        ExceptionSeverity severity,
        String description,
        CompensationType compensationType,
        BigDecimal compensationAmount,
        String status,
        String resolutionNotes,
        String supportCaseId,
        Instant raisedAt,
        Instant resolvedAt
) {
}
