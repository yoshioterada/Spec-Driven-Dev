package com.skishop.platform.aiadvise.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Response DTO for recommendation requests.
 */
public record RecommendationResponse(
    String recommendationId,
    List<RecommendedItem> recommendations,
    double confidence,
    List<String> justifications,
    Map<String, String> campaignHints,
    Instant generatedAt,
    boolean fallbackUsed
) {
    public record RecommendedItem(
        String skuId,
        String name,
        double score,
        String reason
    ) {}
}
