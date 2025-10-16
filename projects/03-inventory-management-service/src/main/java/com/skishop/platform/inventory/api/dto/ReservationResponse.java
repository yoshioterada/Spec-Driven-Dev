package com.skishop.platform.inventory.api.dto;

import com.skishop.platform.inventory.application.ReservationApplicationService.ReservationResult;
import com.skishop.platform.inventory.domain.model.ReservationStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record ReservationResponse(
        @Schema(description = "Reservation identifier", example = "01J8W4GXQ3Q5D8G6X7F9Z4P0QM") String id,
        @Schema(description = "Associated order identifier", example = "ORD-2024-0001") String orderId,
        @Schema(description = "SKU reserved", example = "SKI-ULT-123") String sku,
        @Schema(description = "Warehouse", example = "WH-SEA-001") String warehouseId,
        @Schema(description = "Original requested quantity", example = "2") int requestedQuantity,
        @Schema(description = "Quantity still reserved", example = "2") int reservedQuantity,
        @Schema(description = "Quantity confirmed", example = "0") int confirmedQuantity,
        @Schema(description = "Quantity released", example = "0") int releasedQuantity,
        @Schema(description = "Reservation status", example = "PENDING_CONFIRMATION") ReservationStatus status,
        @Schema(description = "Reservation expiry timestamp") OffsetDateTime expiresAt,
        @Schema(description = "Creation timestamp") OffsetDateTime createdAt,
        @Schema(description = "Last update timestamp") OffsetDateTime updatedAt) {

    public static ReservationResponse fromResult(ReservationResult result) {
        return new ReservationResponse(
                result.id(),
                result.orderId(),
                result.sku(),
                result.warehouseId(),
                result.requestedQuantity(),
                result.reservedQuantity(),
                result.confirmedQuantity(),
                result.releasedQuantity(),
                result.status(),
                result.expiresAt(),
                result.createdAt(),
                result.updatedAt());
    }
}
