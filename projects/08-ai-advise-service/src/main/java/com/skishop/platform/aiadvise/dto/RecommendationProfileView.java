package com.skishop.platform.aiadvise.dto;

import java.time.Instant;
import java.util.Map;

/**
 * Response DTO for profile snapshot retrieval.
 */
public record RecommendationProfileView(
    String profileId,
    String customerHashPrefix,
    String tier,
    Map<String, Double> preferenceWeights,
    String embeddingModel,
    int recentRecommendationCount,
    Instant lastUpdated
) {
}
