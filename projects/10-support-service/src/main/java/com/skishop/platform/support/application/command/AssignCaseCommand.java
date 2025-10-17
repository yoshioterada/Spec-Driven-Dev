package com.skishop.platform.support.application.command;

import jakarta.validation.constraints.NotBlank;

/**
 * Command to assign a support case to an agent.
 */
public record AssignCaseCommand(
    @NotBlank(message = "caseId is required")
    String caseId,

    @NotBlank(message = "assigneeHash is required")
    String assigneeHash
) {
}
