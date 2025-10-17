package com.skishop.platform.delivery.api.dto;

import com.skishop.platform.delivery.domain.enums.ExceptionType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request DTO for raising a shipment exception.
 */
public record RaiseExceptionRequest(
        @NotNull(message = "Exception type is required")
        ExceptionType exceptionType,

        @NotNull(message = "Description is required")
        @Size(min = 10, max = 1000, message = "Description must be between 10 and 1000 characters")
        String description
) {
}
