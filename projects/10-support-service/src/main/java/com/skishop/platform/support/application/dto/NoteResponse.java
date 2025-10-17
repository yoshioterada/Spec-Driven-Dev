package com.skishop.platform.support.application.dto;

import com.skishop.platform.support.domain.entity.CaseNote;
import com.skishop.platform.support.domain.valueobject.NoteVisibility;

import java.time.Instant;

/**
 * DTO for Case Note response.
 */
public record NoteResponse(
    String noteId,
    String authorHash,
    NoteVisibility visibility,
    String content,
    Instant createdAt
) {
    /**
     * Create a NoteResponse from a CaseNote entity.
     */
    public static NoteResponse from(CaseNote note) {
        return new NoteResponse(
            note.getNoteId(),
            note.getAuthorHash(),
            note.getVisibility(),
            note.getContent(),
            note.getCreatedAt()
        );
    }
}
