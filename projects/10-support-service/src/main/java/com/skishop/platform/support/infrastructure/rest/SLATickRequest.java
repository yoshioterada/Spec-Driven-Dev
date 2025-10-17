package com.skishop.platform.support.infrastructure.rest;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * Request for internal SLA scheduler tick processing.
 */
public record SLATickRequest(
    @NotBlank(message = "Timer batch ID is required")
    String timerBatchId,
    
    @NotEmpty(message = "Timer IDs list cannot be empty")
    List<String> timerIds
) {
}
