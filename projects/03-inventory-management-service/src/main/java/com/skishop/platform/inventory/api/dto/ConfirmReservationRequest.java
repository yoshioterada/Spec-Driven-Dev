package com.skishop.platform.inventory.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Positive;

public record ConfirmReservationRequest(
        @Schema(description = "Quantity to confirm; defaults to the remaining reserved quantity", example = "2")
                @Positive(message = "Quantity must be positive")
                Integer quantity,
        @Schema(description = "Correlation identifier to propagate", example = "checkout-flow-123")
                String correlationId,
        @Schema(description = "Hashed actor identifier", example = "user#abc123")
                String actorHash,
        @Schema(description = "Confirmation reason or note", example = "Payment captured") String reason) {}
