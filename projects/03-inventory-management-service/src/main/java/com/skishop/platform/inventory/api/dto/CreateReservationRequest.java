package com.skishop.platform.inventory.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import java.util.List;

public record CreateReservationRequest(
        @Schema(description = "Order identifier requesting the reservation", example = "ORD-2024-0001")
                @NotBlank
                String orderId,
        @Schema(description = "Reservation lines to process") @NotEmpty List<@Valid ReservationLineRequest> lines,
        @Schema(description = "Reservation TTL in seconds", example = "900") Integer ttlSeconds,
        @Schema(description = "Correlation identifier propagated to events", example = "checkout-flow-123")
                String correlationId,
        @Schema(description = "Hashed actor identifier for audit purposes", example = "user#abc123")
                String actorHash) {

    public record ReservationLineRequest(
            @Schema(description = "SKU to reserve", example = "SKI-ULT-123") @NotBlank String sku,
            @Schema(description = "Warehouse to source from", example = "WH-SEA-001") @NotBlank String warehouseId,
            @Schema(description = "Quantity to reserve", example = "2") @Positive int quantity) {}
}
