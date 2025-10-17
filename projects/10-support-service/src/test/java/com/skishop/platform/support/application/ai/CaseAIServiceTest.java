package com.skishop.platform.support.application.ai;

import com.skishop.platform.support.config.TestSecurityConfig;
import com.skishop.platform.support.domain.entity.SupportCase;
import com.skishop.platform.support.domain.repository.SupportCaseRepository;
import com.skishop.platform.support.domain.valueobject.Severity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test for AI service functionality.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestSecurityConfig.class)
class CaseAIServiceTest {

    @Autowired
    private CaseAIService aiService;

    @Autowired
    private SupportCaseRepository caseRepository;

    @Test
    void shouldClassifyCaseWithFallback() {
        // Given
        SupportCase supportCase = new SupportCase(
            "user-hash",
            "payment-refund-issue",
            Severity.HIGH,
            "Refund not received",
            "Customer waiting for refund"
        );
        supportCase = caseRepository.save(supportCase);

        // When
        CaseAIService.CaseClassification classification = aiService.classifyCase(supportCase.getCaseId());

        // Then
        assertThat(classification).isNotNull();
        assertThat(classification.suggestedCategory()).isNotNull();
        assertThat(classification.model()).isEqualTo("rule-based-fallback");
        assertThat(classification.confidence()).isGreaterThan(0);
    }

    @Test
    void shouldSummarizeCaseWithFallback() {
        // Given
        SupportCase supportCase = new SupportCase(
            "user-hash",
            "delivery-issue",
            Severity.MEDIUM,
            "Package delayed",
            "Expected delivery not met"
        );
        supportCase = caseRepository.save(supportCase);

        // When
        String summary = aiService.summarizeCase(supportCase.getCaseId());

        // Then
        assertThat(summary).isNotNull();
        assertThat(summary).contains(supportCase.getCaseId());
        assertThat(summary).contains("Package delayed");
    }

    @Test
    void shouldReturnNullForResponseSuggestionWhenDisabled() {
        // Given
        SupportCase supportCase = new SupportCase(
            "user-hash",
            "inquiry",
            Severity.LOW,
            "General question",
            "How does shipping work?"
        );
        supportCase = caseRepository.save(supportCase);

        // When
        String suggestion = aiService.suggestResponse(supportCase.getCaseId());

        // Then - AI is disabled in test profile, should return null
        assertThat(suggestion).isNull();
    }

    @Test
    void shouldIndicateAIDisabled() {
        // When
        boolean aiEnabled = aiService.isAIEnabled();

        // Then
        assertThat(aiEnabled).isFalse();
    }
}
