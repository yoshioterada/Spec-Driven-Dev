package com.skishop.platform.aiadvise.service;

import com.skishop.platform.aiadvise.domain.FeedbackMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Domain service for classifying feedback sentiment.
 * Phase 3: Uses rule-based classification
 * Phase 4: Can be enhanced with LangChain4j evaluators
 */
@Service
public class FeedbackClassifier {

    private static final Logger logger = LoggerFactory.getLogger(FeedbackClassifier.class);

    // Sentiment thresholds for action-required flagging
    private static final int NEGATIVE_COMMENT_MIN_LENGTH = 10;

    /**
     * Classify sentiment from feedback text and explicit sentiment value.
     */
    public FeedbackMessage.SentimentType classify(String sentimentValue, String comments) {
        logger.debug("Classifying sentiment: {} with comments length: {}", 
                    sentimentValue, comments != null ? comments.length() : 0);

        try {
            // Parse explicit sentiment
            FeedbackMessage.SentimentType sentiment = FeedbackMessage.SentimentType.valueOf(
                sentimentValue.toUpperCase()
            );

            // Enhance classification with comment analysis
            if (comments != null && !comments.isBlank()) {
                sentiment = enhanceWithCommentAnalysis(sentiment, comments);
            }

            logger.info("Classified sentiment as: {}", sentiment);
            return sentiment;

        } catch (IllegalArgumentException e) {
            logger.warn("Invalid sentiment value: {}, defaulting to NEUTRAL", sentimentValue);
            return FeedbackMessage.SentimentType.NEUTRAL;
        }
    }

    /**
     * Determine if feedback requires staff action based on sentiment and content.
     */
    public boolean requiresAction(FeedbackMessage.SentimentType sentiment, String comments) {
        // Flag for action if:
        // 1. Very negative sentiment
        // 2. Negative with substantial comments
        if (sentiment == FeedbackMessage.SentimentType.VERY_NEGATIVE) {
            return true;
        }

        if (sentiment == FeedbackMessage.SentimentType.NEGATIVE) {
            return comments != null && comments.length() >= NEGATIVE_COMMENT_MIN_LENGTH;
        }

        return false;
    }

    /**
     * Enhance sentiment classification with comment analysis.
     * Phase 4: Can integrate LangChain4j sentiment analysis here
     */
    private FeedbackMessage.SentimentType enhanceWithCommentAnalysis(
            FeedbackMessage.SentimentType explicitSentiment, 
            String comments) {
        
        // Simple keyword-based enhancement
        String lowerComments = comments.toLowerCase();
        
        // Check for very negative indicators
        if (containsVeryNegativeKeywords(lowerComments)) {
            return FeedbackMessage.SentimentType.VERY_NEGATIVE;
        }

        // Check for positive indicators that might upgrade neutral
        if (explicitSentiment == FeedbackMessage.SentimentType.NEUTRAL && 
            containsPositiveKeywords(lowerComments)) {
            return FeedbackMessage.SentimentType.POSITIVE;
        }

        return explicitSentiment;
    }

    /**
     * Check for very negative keywords in comments.
     */
    private boolean containsVeryNegativeKeywords(String comments) {
        String[] veryNegativeKeywords = {
            "terrible", "awful", "useless", "worst", "hate", 
            "disgusting", "horrible", "never again"
        };

        for (String keyword : veryNegativeKeywords) {
            if (comments.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Check for positive keywords in comments.
     */
    private boolean containsPositiveKeywords(String comments) {
        String[] positiveKeywords = {
            "excellent", "perfect", "amazing", "love", "great",
            "fantastic", "wonderful", "helpful"
        };

        for (String keyword : positiveKeywords) {
            if (comments.contains(keyword)) {
                return true;
            }
        }
        return false;
    }
}
