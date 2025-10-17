package com.skishop.platform.support.application.command;

import java.time.Instant;

/**
 * Command to snooze SLA timers for a support case.
 * Used when case is awaiting external dependency or customer response.
 */
public record SnoozeCaseCommand(
    String caseId,
    String snoozeReason,
    Instant snoozeUntil
) {
}
