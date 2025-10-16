package com.skishop.platform.inventory.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record SafetyStockUpdateRequest(
        @NotBlank String warehouseId,
        @Min(0) int safetyStock,
        @JsonInclude(JsonInclude.Include.NON_NULL) String reason,
        @JsonInclude(JsonInclude.Include.NON_NULL) String actorHash,
        @JsonInclude(JsonInclude.Include.NON_NULL) String correlationId) {}
