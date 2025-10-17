package com.skishop.platform.support.infrastructure.messaging.events;

import java.time.Instant;

/**
 * Event consumed when AI recommendation model inference is logged.
 * Used for quality metrics and feature flag tuning.
 */
public record RecommendationModelInferenceLoggedEvent(
    String modelName,
    String promptHash,
    Integer feedbackRating,
    String caseId,
    Instant occurredAt
) {
}
