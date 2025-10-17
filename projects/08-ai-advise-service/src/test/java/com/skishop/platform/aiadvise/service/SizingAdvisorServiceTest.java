package com.skishop.platform.aiadvise.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SizingAdvisorServiceTest {

    private SizingAdvisorService sizingAdvisorService;

    @BeforeEach
    void setUp() {
        sizingAdvisorService = new SizingAdvisorService();
    }

    @Test
    void shouldProvideSkiSizingAdvice() {
        // Given
        String customerHash = "abc123def456";
        Map<String, Double> preferenceWeights = Map.of(
            "height", 175.0,
            "weight", 75.0,
            "experience", 0.7 // Advanced skier
        );
        Map<String, Object> skuAttributes = Map.of(
            "category", "skis",
            "length", 170.0,
            "width", 85.0
        );

        // When
        SizingAdvisorService.SizingAdvice advice = 
            sizingAdvisorService.advise(customerHash, preferenceWeights, skuAttributes);

        // Then
        assertThat(advice).isNotNull();
        assertThat(advice.getRecommendedSize()).contains("cm");
        assertThat(advice.getConfidence()).isGreaterThan(0.8); // High confidence with all data
        assertThat(advice.getRationale()).contains("skis");
    }

    @Test
    void shouldProvideBootSizingAdvice() {
        // Given
        String customerHash = "def789ghi012";
        Map<String, Double> preferenceWeights = Map.of(
            "height", 165.0,
            "weight", 60.0
        );
        Map<String, Object> skuAttributes = Map.of(
            "category", "boots"
        );

        // When
        SizingAdvisorService.SizingAdvice advice = 
            sizingAdvisorService.advise(customerHash, preferenceWeights, skuAttributes);

        // Then
        assertThat(advice).isNotNull();
        assertThat(advice.getRecommendedSize()).contains("MP"); // Mondopoint
        assertThat(advice.getConfidence()).isGreaterThanOrEqualTo(0.6);
    }

    @Test
    void shouldProvideSnowboardSizingAdvice() {
        // Given
        String customerHash = "ghi345jkl678";
        Map<String, Double> preferenceWeights = Map.of(
            "height", 170.0,
            "weight", 70.0,
            "experience", 0.3 // Beginner
        );
        Map<String, Object> skuAttributes = Map.of(
            "category", "snowboard"
        );

        // When
        SizingAdvisorService.SizingAdvice advice = 
            sizingAdvisorService.advise(customerHash, preferenceWeights, skuAttributes);

        // Then
        assertThat(advice).isNotNull();
        assertThat(advice.getRecommendedSize()).contains("cm");
        assertThat(advice.getConfidence()).isGreaterThan(0.8);
    }

    @Test
    void shouldHandlePartialPreferenceData() {
        // Given
        String customerHash = "jkl901mno234";
        Map<String, Double> preferenceWeights = Map.of(
            "height", 180.0
            // Missing weight and experience
        );
        Map<String, Object> skuAttributes = Map.of(
            "category", "skis"
        );

        // When
        SizingAdvisorService.SizingAdvice advice = 
            sizingAdvisorService.advise(customerHash, preferenceWeights, skuAttributes);

        // Then
        assertThat(advice).isNotNull();
        assertThat(advice.getRecommendedSize()).isNotEmpty();
        assertThat(advice.getConfidence()).isLessThan(0.7); // Lower confidence with partial data
    }

    @Test
    void shouldHandleUnknownCategory() {
        // Given
        String customerHash = "mno567pqr890";
        Map<String, Double> preferenceWeights = Map.of(
            "height", 170.0
        );
        Map<String, Object> skuAttributes = Map.of(
            "category", "helmet" // Not specifically sized
        );

        // When
        SizingAdvisorService.SizingAdvice advice = 
            sizingAdvisorService.advise(customerHash, preferenceWeights, skuAttributes);

        // Then
        assertThat(advice).isNotNull();
        assertThat(advice.getRecommendedSize()).isEqualTo("standard");
    }

    @Test
    void shouldAdjustForHeavierWeight() {
        // Given - Heavy skier should get longer skis
        Map<String, Double> heavyPreferences = Map.of(
            "height", 175.0,
            "weight", 95.0,
            "experience", 0.5
        );
        Map<String, Object> skuAttributes = Map.of(
            "category", "skis"
        );

        // When
        SizingAdvisorService.SizingAdvice advice = 
            sizingAdvisorService.advise("test", heavyPreferences, skuAttributes);

        // Then
        double recommendedLength = Double.parseDouble(
            advice.getRecommendedSize().replace("cm", "")
        );
        assertThat(recommendedLength).isGreaterThan(170.0);
    }

    @Test
    void shouldAdjustForLighterWeight() {
        // Given - Light skier should get shorter skis
        Map<String, Double> lightPreferences = Map.of(
            "height", 175.0,
            "weight", 55.0,
            "experience", 0.5
        );
        Map<String, Object> skuAttributes = Map.of(
            "category", "skis"
        );

        // When
        SizingAdvisorService.SizingAdvice advice = 
            sizingAdvisorService.advise("test", lightPreferences, skuAttributes);

        // Then
        double recommendedLength = Double.parseDouble(
            advice.getRecommendedSize().replace("cm", "")
        );
        assertThat(recommendedLength).isLessThan(175.0);
    }
}
