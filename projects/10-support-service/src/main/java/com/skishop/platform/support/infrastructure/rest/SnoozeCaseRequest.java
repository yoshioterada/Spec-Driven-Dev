package com.skishop.platform.support.infrastructure.rest;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

/**
 * Request to snooze SLA timers for a support case.
 */
public record SnoozeCaseRequest(
    @NotBlank(message = "Snooze reason is required")
    String snoozeReason,
    
    @NotNull(message = "Snooze until timestamp is required")
    Instant snoozeUntil
) {
}
