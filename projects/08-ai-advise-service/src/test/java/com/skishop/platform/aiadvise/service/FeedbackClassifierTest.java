package com.skishop.platform.aiadvise.service;

import com.skishop.platform.aiadvise.domain.FeedbackMessage;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for FeedbackClassifier.
 */
class FeedbackClassifierTest {

    private final FeedbackClassifier classifier = new FeedbackClassifier();

    @Test
    void shouldClassifyPositiveSentiment() {
        FeedbackMessage.SentimentType sentiment = classifier.classify("POSITIVE", null);
        
        assertThat(sentiment).isEqualTo(FeedbackMessage.SentimentType.POSITIVE);
    }

    @Test
    void shouldClassifyNegativeSentiment() {
        FeedbackMessage.SentimentType sentiment = classifier.classify("NEGATIVE", null);
        
        assertThat(sentiment).isEqualTo(FeedbackMessage.SentimentType.NEGATIVE);
    }

    @Test
    void shouldEnhanceToVeryNegativeWithKeywords() {
        FeedbackMessage.SentimentType sentiment = classifier.classify(
            "NEGATIVE", 
            "This is terrible and awful"
        );
        
        assertThat(sentiment).isEqualTo(FeedbackMessage.SentimentType.VERY_NEGATIVE);
    }

    @Test
    void shouldUpgradeNeutralToPositiveWithKeywords() {
        FeedbackMessage.SentimentType sentiment = classifier.classify(
            "NEUTRAL", 
            "This is excellent and amazing"
        );
        
        assertThat(sentiment).isEqualTo(FeedbackMessage.SentimentType.POSITIVE);
    }

    @Test
    void shouldDefaultToNeutralForInvalidSentiment() {
        FeedbackMessage.SentimentType sentiment = classifier.classify("INVALID", null);
        
        assertThat(sentiment).isEqualTo(FeedbackMessage.SentimentType.NEUTRAL);
    }

    @Test
    void shouldRequireActionForVeryNegative() {
        boolean requiresAction = classifier.requiresAction(
            FeedbackMessage.SentimentType.VERY_NEGATIVE, 
            "Bad"
        );
        
        assertThat(requiresAction).isTrue();
    }

    @Test
    void shouldRequireActionForNegativeWithComments() {
        boolean requiresAction = classifier.requiresAction(
            FeedbackMessage.SentimentType.NEGATIVE, 
            "This recommendation was completely wrong for my needs"
        );
        
        assertThat(requiresAction).isTrue();
    }

    @Test
    void shouldNotRequireActionForNegativeWithoutComments() {
        boolean requiresAction = classifier.requiresAction(
            FeedbackMessage.SentimentType.NEGATIVE, 
            "Bad"
        );
        
        assertThat(requiresAction).isFalse();
    }

    @Test
    void shouldNotRequireActionForPositive() {
        boolean requiresAction = classifier.requiresAction(
            FeedbackMessage.SentimentType.POSITIVE, 
            "Great recommendations!"
        );
        
        assertThat(requiresAction).isFalse();
    }
}
