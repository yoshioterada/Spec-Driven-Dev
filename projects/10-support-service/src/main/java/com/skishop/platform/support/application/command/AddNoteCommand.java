package com.skishop.platform.support.application.command;

import com.skishop.platform.support.domain.valueobject.NoteVisibility;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Command to add a note to a support case.
 */
public record AddNoteCommand(
    @NotBlank(message = "caseId is required")
    String caseId,

    @NotBlank(message = "authorHash is required")
    @Size(max = 64)
    String authorHash,

    @NotNull(message = "visibility is required")
    NoteVisibility visibility,

    @NotBlank(message = "content is required")
    @Size(max = 10000)
    String content
) {
}
