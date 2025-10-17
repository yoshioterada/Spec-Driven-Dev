package com.skishop.platform.aiadvise.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Request DTO for submitting feedback about a recommendation.
 */
public record FeedbackRequest(
    @NotNull
    String recommendationId,
    
    @NotNull
    String sentiment,
    
    String comments,
    
    String channel
) {
}
