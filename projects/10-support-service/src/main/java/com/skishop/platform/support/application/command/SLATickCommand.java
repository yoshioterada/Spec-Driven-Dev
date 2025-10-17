package com.skishop.platform.support.application.command;

import java.util.List;

/**
 * Command for internal SLA scheduler tick processing.
 * Processes batch of timer IDs for breach detection.
 */
public record SLATickCommand(
    String timerBatchId,
    List<String> timerIds
) {
}
