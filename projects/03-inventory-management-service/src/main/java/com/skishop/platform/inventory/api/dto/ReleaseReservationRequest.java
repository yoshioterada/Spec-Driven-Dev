package com.skishop.platform.inventory.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

public record ReleaseReservationRequest(
        @Schema(description = "Quantity to release; defaults to the remaining reserved quantity", example = "1")
                @Positive(message = "Quantity must be positive")
                Integer quantity,
        @Schema(description = "Correlation identifier to propagate", example = "checkout-flow-123")
                String correlationId,
        @Schema(description = "Hashed actor identifier", example = "user#abc123")
                String actorHash,
        @Schema(description = "Release reason", example = "Customer cancelled") @NotBlank String reason) {}
