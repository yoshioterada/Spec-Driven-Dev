package com.skishop.platform.aiadvise.service;

import com.skishop.platform.aiadvise.domain.OutboxMessage;
import com.skishop.platform.aiadvise.domain.RecommendationProfile;
import com.skishop.platform.aiadvise.domain.RecommendationResult;
import com.skishop.platform.aiadvise.dto.CheckoutRecommendRequest;
import com.skishop.platform.aiadvise.dto.RecommendationResponse;
import com.skishop.platform.aiadvise.repository.OutboxMessageRepository;
import com.skishop.platform.aiadvise.repository.RecommendationProfileRepository;
import com.skishop.platform.aiadvise.repository.RecommendationResultRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Application service for recommendation coordination - orchestrates domain services,
 * manages caching, and handles outbox events.
 */
@Service
public class RecommendationApplicationService {

    private static final Logger logger = LoggerFactory.getLogger(RecommendationApplicationService.class);

    private final RecommendationEngine recommendationEngine;
    private final RecommendationProfileRepository profileRepository;
    private final RecommendationResultRepository resultRepository;
    private final OutboxMessageRepository outboxRepository;

    public RecommendationApplicationService(
            RecommendationEngine recommendationEngine,
            RecommendationProfileRepository profileRepository,
            RecommendationResultRepository resultRepository,
            OutboxMessageRepository outboxRepository) {
        this.recommendationEngine = recommendationEngine;
        this.profileRepository = profileRepository;
        this.resultRepository = resultRepository;
        this.outboxRepository = outboxRepository;
    }

    /**
     * Generate checkout-time recommendations with transactional outbox.
     */
    @Transactional
    public RecommendationResponse generateCheckoutAdvice(CheckoutRecommendRequest request) {
        logger.info("Generating checkout advice for cart: {}", request.cartId());

        // Get or create profile
        RecommendationProfile profile = getOrCreateProfile(request.customerHash());

        // Build context
        RecommendationEngine.RecommendationContext context = 
            new RecommendationEngine.RecommendationContext(
                request.cartId(),
                request.skuIds(),
                request.channel(),
                request.locale(),
                request.featureFlags()
            );

        // Generate recommendations
        RecommendationResult result = recommendationEngine.generateSuggestions(profile, context);
        
        // Persist result
        resultRepository.save(result);

        // Log inference
        RecommendationEngine.InferenceMetrics metrics = 
            new RecommendationEngine.InferenceMetrics(
                result.getInferenceLatencyMs(),
                0, // Token count (Phase 3 with LangChain4j)
                result.isFallbackUsed()
            );
        recommendationEngine.logInference(result, metrics);

        // Create outbox events
        createOutboxEvents(result, request.cartId());

        // Build response
        return buildResponse(result);
    }

    /**
     * Get or create a recommendation profile for a customer.
     */
    private RecommendationProfile getOrCreateProfile(String customerHash) {
        final String effectiveCustomerHash;
        if (customerHash == null || customerHash.isBlank()) {
            // Anonymous user - create temporary profile
            effectiveCustomerHash = "anonymous-" + Instant.now().toEpochMilli();
        } else {
            effectiveCustomerHash = customerHash;
        }

        return profileRepository.findByCustomerHash(effectiveCustomerHash)
            .orElseGet(() -> {
                logger.debug("Creating new profile for customer: {}", effectiveCustomerHash);
                RecommendationProfile newProfile = new RecommendationProfile(effectiveCustomerHash);
                return profileRepository.save(newProfile);
            });
    }

    /**
     * Create outbox messages for recommendation events.
     */
    private void createOutboxEvents(RecommendationResult result, String cartId) {
        // Recommendation.Suggestion.Generated event
        Map<String, Object> suggestionPayload = new HashMap<>();
        suggestionPayload.put("recommendationId", result.getId());
        suggestionPayload.put("profileId", result.getProfileId());
        suggestionPayload.put("recommendedSkuIds", result.getRecommendedSkuIds());
        suggestionPayload.put("confidence", result.getConfidence());
        suggestionPayload.put("fallbackUsed", result.isFallbackUsed());
        suggestionPayload.put("cartId", cartId);
        suggestionPayload.put("generatedAt", result.getGeneratedAt());

        OutboxMessage suggestionEvent = new OutboxMessage(
            "Recommendation.Suggestion.Generated",
            suggestionPayload
        );
        outboxRepository.save(suggestionEvent);

        // Recommendation.Model.InferenceLogged event
        Map<String, Object> inferencePayload = new HashMap<>();
        inferencePayload.put("inferenceId", result.getId());
        inferencePayload.put("profileId", result.getProfileId());
        inferencePayload.put("latencyMs", result.getInferenceLatencyMs());
        inferencePayload.put("fallbackUsed", result.isFallbackUsed());
        inferencePayload.put("confidence", result.getConfidence());
        inferencePayload.put("timestamp", result.getGeneratedAt());

        OutboxMessage inferenceEvent = new OutboxMessage(
            "Recommendation.Model.InferenceLogged",
            inferencePayload
        );
        outboxRepository.save(inferenceEvent);

        logger.debug("Created outbox events for recommendation: {}", result.getId());
    }

    /**
     * Build response DTO from recommendation result.
     */
    private RecommendationResponse buildResponse(RecommendationResult result) {
        List<RecommendationResponse.RecommendedItem> items = result.getRecommendedSkuIds().stream()
            .map(skuId -> new RecommendationResponse.RecommendedItem(
                skuId,
                "Product " + skuId, // Phase 3: fetch from catalog service
                0.85, // Phase 3: individual scores
                "Popular choice" // Phase 3: detailed reasoning
            ))
            .collect(Collectors.toList());

        Map<String, String> campaignHints = new HashMap<>();
        if (result.isCampaignApplied()) {
            campaignHints.put("campaignType", "seasonal");
        }

        return new RecommendationResponse(
            result.getId(),
            items,
            result.getConfidence(),
            result.getJustificationCodes(),
            campaignHints,
            result.getGeneratedAt(),
            result.isFallbackUsed()
        );
    }
}
