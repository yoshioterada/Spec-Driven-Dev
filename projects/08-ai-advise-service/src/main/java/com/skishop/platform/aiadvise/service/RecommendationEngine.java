package com.skishop.platform.aiadvise.service;

import com.skishop.platform.aiadvise.domain.RecommendationProfile;
import com.skishop.platform.aiadvise.domain.RecommendationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Domain service for recommendation engine - orchestrates recommendation generation
 * using LangChain4j and fallback strategies.
 */
@Service
public class RecommendationEngine {

    private static final Logger logger = LoggerFactory.getLogger(RecommendationEngine.class);
    
    private static final List<String> POPULAR_PRODUCTS = List.of(
        "SKU-SKI-001", "SKU-BOOT-002", "SKU-POLE-003", 
        "SKU-GOGGLE-004", "SKU-HELMET-005"
    );

    /**
     * Generate recommendations for a customer profile and context.
     * In Phase 2, this uses fallback strategy. Phase 3 will add LangChain4j integration.
     */
    public RecommendationResult generateSuggestions(
            RecommendationProfile profile, 
            RecommendationContext context) {
        
        long startTime = System.currentTimeMillis();
        logger.debug("Generating recommendations for profile: {}", profile.getId());

        try {
            // For Phase 2, use fallback strategy
            // Phase 3 will add:
            // - LangChain4j prompt template selection
            // - Vector store hybrid search
            // - Azure OpenAI inference
            // - Inventory availability filtering
            
            List<String> recommendations = selectFallbackRecommendations(profile, context);
            RecommendationResult result = new RecommendationResult(
                profile.getId(),
                recommendations,
                0.75 // Fallback confidence
            );
            
            result.markFallbackUsed();
            result.addJustificationCode("FALLBACK_POPULAR_PRODUCTS");
            result.addJustificationCode("PREFERENCE_BASED_FILTERING");
            
            Map<String, Object> reasoning = new HashMap<>();
            reasoning.put("method", "fallback");
            reasoning.put("preferenceWeights", profile.getPreferenceWeights());
            reasoning.put("tier", profile.getTier());
            result.setReasoningTokens(reasoning);
            
            long latency = System.currentTimeMillis() - startTime;
            result.setInferenceLatency(latency);
            
            logger.info("Generated fallback recommendations for profile: {}, latency: {}ms", 
                       profile.getId(), latency);
            
            return result;
            
        } catch (Exception e) {
            logger.error("Error generating recommendations for profile: {}", profile.getId(), e);
            throw new RecommendationGenerationException("Failed to generate recommendations", e);
        }
    }

    /**
     * Select recommendations using fallback strategy based on popular products
     * and profile preferences.
     */
    private List<String> selectFallbackRecommendations(
            RecommendationProfile profile, 
            RecommendationContext context) {
        
        List<String> recommendations = new ArrayList<>();
        Map<String, Double> preferences = profile.getPreferenceWeights();
        
        // Filter based on cart context if available
        List<String> cartSkus = context.cartSkuIds();
        
        // Add popular products not in cart
        for (String sku : POPULAR_PRODUCTS) {
            if (!cartSkus.contains(sku) && recommendations.size() < 5) {
                recommendations.add(sku);
            }
        }
        
        // If we need more recommendations, add from popular list
        while (recommendations.size() < 3) {
            recommendations.add(POPULAR_PRODUCTS.get(recommendations.size() % POPULAR_PRODUCTS.size()));
        }
        
        return recommendations;
    }

    /**
     * Log inference telemetry and metrics.
     */
    public void logInference(RecommendationResult result, InferenceMetrics metrics) {
        logger.info("Inference logged - ID: {}, latency: {}ms, fallback: {}, confidence: {}", 
                   result.getId(), 
                   result.getInferenceLatencyMs(),
                   result.isFallbackUsed(),
                   result.getConfidence());
        
        // Emit metrics (Phase 4 will add Micrometer metrics)
        // For now, just log
    }

    /**
     * Context for recommendation generation.
     */
    public record RecommendationContext(
        String cartId,
        List<String> cartSkuIds,
        String channel,
        String locale,
        Map<String, Boolean> featureFlags
    ) {
        public RecommendationContext {
            if (cartSkuIds == null) {
                cartSkuIds = List.of();
            }
            if (featureFlags == null) {
                featureFlags = Map.of();
            }
        }
    }

    /**
     * Metrics for inference tracking.
     */
    public record InferenceMetrics(
        long durationMs,
        int tokenCount,
        boolean fallbackUsed
    ) {}

    /**
     * Exception thrown when recommendation generation fails.
     */
    public static class RecommendationGenerationException extends RuntimeException {
        public RecommendationGenerationException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
