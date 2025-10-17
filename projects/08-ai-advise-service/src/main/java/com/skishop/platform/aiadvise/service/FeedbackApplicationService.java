package com.skishop.platform.aiadvise.service;

import com.skishop.platform.aiadvise.domain.FeedbackMessage;
import com.skishop.platform.aiadvise.domain.OutboxMessage;
import com.skishop.platform.aiadvise.domain.RecommendationProfile;
import com.skishop.platform.aiadvise.domain.RecommendationResult;
import com.skishop.platform.aiadvise.dto.FeedbackAcknowledgement;
import com.skishop.platform.aiadvise.dto.FeedbackRequest;
import com.skishop.platform.aiadvise.repository.FeedbackMessageRepository;
import com.skishop.platform.aiadvise.repository.OutboxMessageRepository;
import com.skishop.platform.aiadvise.repository.RecommendationProfileRepository;
import com.skishop.platform.aiadvise.repository.RecommendationResultRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Application service for feedback ingestion and processing.
 */
@Service
public class FeedbackApplicationService {

    private static final Logger logger = LoggerFactory.getLogger(FeedbackApplicationService.class);

    private final FeedbackClassifier feedbackClassifier;
    private final FeedbackMessageRepository feedbackRepository;
    private final RecommendationResultRepository resultRepository;
    private final RecommendationProfileRepository profileRepository;
    private final OutboxMessageRepository outboxRepository;

    public FeedbackApplicationService(
            FeedbackClassifier feedbackClassifier,
            FeedbackMessageRepository feedbackRepository,
            RecommendationResultRepository resultRepository,
            RecommendationProfileRepository profileRepository,
            OutboxMessageRepository outboxRepository) {
        this.feedbackClassifier = feedbackClassifier;
        this.feedbackRepository = feedbackRepository;
        this.resultRepository = resultRepository;
        this.profileRepository = profileRepository;
        this.outboxRepository = outboxRepository;
    }

    /**
     * Submit and process user feedback about a recommendation.
     */
    @Transactional
    public FeedbackAcknowledgement submitFeedback(FeedbackRequest request, String customerHash) {
        logger.info("Processing feedback for recommendation: {}", request.recommendationId());

        // Classify sentiment
        FeedbackMessage.SentimentType sentiment = feedbackClassifier.classify(
            request.sentiment(), 
            request.comments()
        );

        // Create feedback message
        FeedbackMessage feedback = new FeedbackMessage(request.recommendationId(), sentiment);
        feedback.setCustomerHash(customerHash);
        feedback.setComments(request.comments());
        feedback.setChannel(request.channel());

        // Check if action is required
        boolean actionRequired = feedbackClassifier.requiresAction(sentiment, request.comments());
        if (actionRequired) {
            feedback.markActionRequired();
        }

        // Save feedback
        feedbackRepository.save(feedback);

        // Update profile based on feedback
        updateProfileWithFeedback(request.recommendationId(), sentiment);

        // Create outbox event
        createFeedbackReceivedEvent(feedback);

        logger.info("Feedback processed: {}, sentiment: {}, action required: {}", 
                   feedback.getId(), sentiment, actionRequired);

        return new FeedbackAcknowledgement(
            feedback.getId(),
            "RECEIVED",
            feedback.getId(), // Follow-up token
            Instant.now()
        );
    }

    /**
     * Update recommendation profile based on feedback.
     */
    private void updateProfileWithFeedback(String recommendationId, FeedbackMessage.SentimentType sentiment) {
        // Find the recommendation result
        Optional<RecommendationResult> resultOpt = resultRepository.findById(recommendationId);
        if (resultOpt.isEmpty()) {
            logger.warn("Recommendation result not found for feedback: {}", recommendationId);
            return;
        }

        RecommendationResult result = resultOpt.get();
        
        // Find the profile
        Optional<RecommendationProfile> profileOpt = profileRepository.findById(result.getProfileId());
        if (profileOpt.isEmpty()) {
            logger.warn("Profile not found for recommendation: {}", recommendationId);
            return;
        }

        RecommendationProfile profile = profileOpt.get();

        // Adjust preference weights based on sentiment
        double adjustment = calculateWeightAdjustment(sentiment);
        
        // Apply adjustment to recommended SKUs
        for (String skuId : result.getRecommendedSkuIds()) {
            // Extract category from SKU (simplified - in production would lookup from catalog)
            String category = extractCategoryFromSku(skuId);
            if (category != null) {
                Double currentWeight = profile.getPreferenceWeights().getOrDefault(category, 0.0);
                profile.updatePreferenceWeight(category, currentWeight + adjustment);
            }
        }

        profileRepository.save(profile);
        logger.debug("Profile updated with feedback adjustment: {}", adjustment);
    }

    /**
     * Calculate preference weight adjustment based on sentiment.
     */
    private double calculateWeightAdjustment(FeedbackMessage.SentimentType sentiment) {
        return switch (sentiment) {
            case POSITIVE -> 0.5;
            case NEUTRAL -> 0.0;
            case NEGATIVE -> -0.3;
            case VERY_NEGATIVE -> -0.7;
        };
    }

    /**
     * Extract category from SKU for preference adjustment.
     * Simplified implementation - production would use catalog service.
     */
    private String extractCategoryFromSku(String skuId) {
        if (skuId.contains("SKI")) return "SKI";
        if (skuId.contains("BOOT")) return "BOOT";
        if (skuId.contains("POLE")) return "POLE";
        if (skuId.contains("GOGGLE")) return "GOGGLE";
        if (skuId.contains("HELMET")) return "HELMET";
        return null;
    }

    /**
     * Create outbox event for feedback reception.
     */
    private void createFeedbackReceivedEvent(FeedbackMessage feedback) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("feedbackId", feedback.getId());
        payload.put("recommendationId", feedback.getRecommendationId());
        payload.put("sentiment", feedback.getSentiment().name());
        payload.put("actionRequired", feedback.isActionRequired());
        payload.put("channel", feedback.getChannel());
        payload.put("timestamp", feedback.getCreatedAt());

        OutboxMessage outboxMessage = new OutboxMessage(
            "Recommendation.Feedback.Received",
            payload
        );
        outboxRepository.save(outboxMessage);

        logger.debug("Created outbox event for feedback: {}", feedback.getId());
    }
}
