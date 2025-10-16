package com.skishop.platform.inventory.api.dto;

import com.skishop.platform.inventory.domain.model.ReplenishmentSuggestion;
import java.time.OffsetDateTime;

public record ReplenishmentSuggestionResponse(
        String id,
        String sku,
        String warehouseId,
        String channel,
        int suggestedQuantity,
        int safetyStock,
        int availableQuantity,
        ReplenishmentSuggestion.Status status,
        String reason,
        Integer leadTimeDays,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {

    public static ReplenishmentSuggestionResponse from(ReplenishmentSuggestion suggestion) {
        return new ReplenishmentSuggestionResponse(
                suggestion.id(),
                suggestion.sku(),
                suggestion.warehouseId(),
                suggestion.channel(),
                suggestion.suggestedQuantity(),
                suggestion.safetyStock(),
                suggestion.availableQuantity(),
                suggestion.status(),
                suggestion.reason(),
                suggestion.leadTimeDays(),
                suggestion.createdAt(),
                suggestion.updatedAt());
    }
}
