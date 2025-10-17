package com.skishop.platform.support.application.command;

import jakarta.validation.constraints.NotBlank;

/**
 * Command to escalate a support case to the next tier.
 */
public record EscalateCaseCommand(
    @NotBlank(message = "caseId is required")
    String caseId,

    String reason
) {
}
