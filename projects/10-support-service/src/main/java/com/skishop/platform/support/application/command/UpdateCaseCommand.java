package com.skishop.platform.support.application.command;

import com.skishop.platform.support.domain.valueobject.Severity;
import jakarta.validation.constraints.NotBlank;

/**
 * Command to update a support case (category, severity, etc.).
 */
public record UpdateCaseCommand(
    @NotBlank(message = "caseId is required")
    String caseId,

    String category,

    Severity severity
) {
}
