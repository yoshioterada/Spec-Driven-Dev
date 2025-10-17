package com.skishop.platform.support.infrastructure.rest;

import com.skishop.platform.support.domain.valueobject.Severity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * REST request DTO for creating a support case.
 */
public record CreateCaseRequest(
    @NotBlank(message = "userHash is required")
    @Size(max = 64)
    String userHash,

    @NotBlank(message = "category is required")
    @Size(max = 100)
    String category,

    @NotNull(message = "severity is required")
    Severity severity,

    @NotBlank(message = "summary is required")
    @Size(max = 500)
    String summary,

    @Size(max = 10000)
    String description,

    String orderId,

    String shipmentId,

    String rmaId
) {
}
