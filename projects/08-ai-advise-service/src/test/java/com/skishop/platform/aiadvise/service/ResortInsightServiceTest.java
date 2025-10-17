package com.skishop.platform.aiadvise.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ResortInsightServiceTest {

    private ResortInsightService resortInsightService;

    @BeforeEach
    void setUp() {
        resortInsightService = new ResortInsightService();
    }

    @Test
    void shouldGetResortBriefForWhistler() {
        // When
        ResortInsightService.ResortInsight insight = 
            resortInsightService.getResortBrief("WHISTLER");

        // Then
        assertThat(insight).isNotNull();
        assertThat(insight.getResortCode()).isEqualTo("WHISTLER");
        assertThat(insight.getConditions()).isNotEmpty();
        assertThat(insight.getSnowDepthCm()).isGreaterThan(0);
        assertThat(insight.getSummary()).isNotEmpty();
        assertThat(insight.getAdvisory()).isNotEmpty();
        assertThat(insight.isFallbackData()).isFalse();
    }

    @Test
    void shouldGetResortBriefForVail() {
        // When
        ResortInsightService.ResortInsight insight = 
            resortInsightService.getResortBrief("VAIL");

        // Then
        assertThat(insight).isNotNull();
        assertThat(insight.getResortCode()).isEqualTo("VAIL");
        assertThat(insight.getConditions()).isNotEmpty();
        assertThat(insight.isFallbackData()).isFalse();
    }

    @Test
    void shouldGetResortBriefForAspen() {
        // When
        ResortInsightService.ResortInsight insight = 
            resortInsightService.getResortBrief("ASPEN");

        // Then
        assertThat(insight).isNotNull();
        assertThat(insight.getResortCode()).isEqualTo("ASPEN");
        assertThat(insight.getConditions()).isNotEmpty();
        assertThat(insight.isFallbackData()).isFalse();
    }

    @Test
    void shouldGetResortBriefForJackson() {
        // When
        ResortInsightService.ResortInsight insight = 
            resortInsightService.getResortBrief("JACKSON");

        // Then
        assertThat(insight).isNotNull();
        assertThat(insight.getResortCode()).isEqualTo("JACKSON");
        assertThat(insight.getConditions()).isEqualTo("Variable");
        assertThat(insight.getSnowDepthCm()).isGreaterThan(200);
        assertThat(insight.isFallbackData()).isFalse();
    }

    @Test
    void shouldHandleUnknownResort() {
        // When
        ResortInsightService.ResortInsight insight = 
            resortInsightService.getResortBrief("UNKNOWN_RESORT");

        // Then
        assertThat(insight).isNotNull();
        assertThat(insight.getResortCode()).isEqualTo("UNKNOWN_RESORT");
        assertThat(insight.getConditions()).isEqualTo("Fair");
        assertThat(insight.getSummary()).contains("Standard winter conditions");
        assertThat(insight.isFallbackData()).isFalse();
    }

    @Test
    void shouldIncludeTemperatureData() {
        // When
        ResortInsightService.ResortInsight insight = 
            resortInsightService.getResortBrief("WHISTLER");

        // Then
        assertThat(insight.getTemperatureCelsius()).isLessThan(5.0);
        assertThat(insight.getWindSpeedKmh()).isGreaterThanOrEqualTo(0.0);
    }

    @Test
    void shouldIncludeTimestamp() {
        // When
        ResortInsightService.ResortInsight insight = 
            resortInsightService.getResortBrief("VAIL");

        // Then
        assertThat(insight.getUpdatedAt()).isNotNull();
    }

    @Test
    void shouldProvideHelpfulAdvisory() {
        // When
        ResortInsightService.ResortInsight insight = 
            resortInsightService.getResortBrief("ASPEN");

        // Then
        assertThat(insight.getAdvisory()).isNotEmpty();
        assertThat(insight.getAdvisory().length()).isGreaterThan(20); // Meaningful advisory
    }

    @Test
    void shouldCacheResults() {
        // Given - First call
        ResortInsightService.ResortInsight firstCall = 
            resortInsightService.getResortBrief("WHISTLER");

        // When - Second call should hit cache
        ResortInsightService.ResortInsight secondCall = 
            resortInsightService.getResortBrief("WHISTLER");

        // Then - Should return same data
        assertThat(secondCall.getResortCode()).isEqualTo(firstCall.getResortCode());
        assertThat(secondCall.getConditions()).isEqualTo(firstCall.getConditions());
    }
}
