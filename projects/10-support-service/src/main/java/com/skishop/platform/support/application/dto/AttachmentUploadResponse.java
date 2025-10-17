package com.skishop.platform.support.application.dto;

/**
 * Response DTO containing pre-signed URL for uploading attachments.
 */
public record AttachmentUploadResponse(
    String uploadUrl,
    String storageKey,
    String expiresAt,
    long maxSizeBytes,
    String[] allowedContentTypes
) {
}
