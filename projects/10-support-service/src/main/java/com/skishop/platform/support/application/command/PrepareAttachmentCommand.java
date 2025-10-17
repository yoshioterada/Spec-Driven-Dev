package com.skishop.platform.support.application.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Command to prepare an attachment upload for a support case.
 */
public record PrepareAttachmentCommand(
    @NotBlank(message = "caseId is required")
    String caseId,

    @NotBlank(message = "fileName is required")
    @Size(max = 255)
    String fileName,

    @NotBlank(message = "contentType is required")
    @Size(max = 100)
    String contentType,

    @NotNull(message = "sizeBytes is required")
    @Positive
    Long sizeBytes
) {
}
