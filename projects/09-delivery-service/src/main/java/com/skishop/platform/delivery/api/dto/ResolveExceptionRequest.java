package com.skishop.platform.delivery.api.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request DTO for resolving a shipment exception.
 */
public record ResolveExceptionRequest(
        @NotNull(message = "Resolution notes are required")
        @Size(min = 10, max = 1000, message = "Resolution notes must be between 10 and 1000 characters")
        String resolutionNotes
) {
}
