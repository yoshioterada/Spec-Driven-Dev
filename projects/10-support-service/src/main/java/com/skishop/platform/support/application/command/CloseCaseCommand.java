package com.skishop.platform.support.application.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Command to close a support case.
 */
public record CloseCaseCommand(
    @NotBlank(message = "caseId is required")
    String caseId,

    @NotBlank(message = "resolutionCode is required")
    @Size(max = 100)
    String resolutionCode,

    @Size(max = 1000)
    String resolutionSummary
) {
}
