package com.skishop.platform.aiadvise.dto;

import java.time.Instant;

/**
 * Response DTO for feedback submission acknowledgement.
 */
public record FeedbackAcknowledgement(
    String feedbackId,
    String status,
    String followUpToken,
    Instant processedAt
) {
}
