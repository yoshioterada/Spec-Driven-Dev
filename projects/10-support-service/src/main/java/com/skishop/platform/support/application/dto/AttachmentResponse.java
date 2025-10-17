package com.skishop.platform.support.application.dto;

import com.skishop.platform.support.domain.entity.CaseAttachment;

import java.time.Instant;

/**
 * DTO for Case Attachment response.
 */
public record AttachmentResponse(
    String attachmentId,
    String fileName,
    String mediaType,
    Long sizeBytes,
    Instant createdAt
) {
    /**
     * Create an AttachmentResponse from a CaseAttachment entity.
     */
    public static AttachmentResponse from(CaseAttachment attachment) {
        return new AttachmentResponse(
            attachment.getAttachmentId(),
            attachment.getFileName(),
            attachment.getMediaType(),
            attachment.getSizeBytes(),
            attachment.getCreatedAt()
        );
    }
}
