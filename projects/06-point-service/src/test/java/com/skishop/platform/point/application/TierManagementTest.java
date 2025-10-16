package com.skishop.platform.point.application;

import com.skishop.platform.point.domain.model.TierLevel;
import com.skishop.platform.point.domain.model.TierProgress;
import com.skishop.platform.point.domain.repository.TierProgressRepository;
import com.skishop.platform.point.testing.PostgresTestContainer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class TierManagementTest extends PostgresTestContainer {

    @Autowired
    private TierApplicationService tierService;

    @Autowired
    private TierProgressRepository tierProgressRepository;

    @Test
    void testEvaluateTier_NewCustomer_StartsAtBronze() {
        // Given
        String customerId = "01h3k4n5m6p7q8r9s0t1u2v3w9";

        // When
        TierLevel tier = tierService.evaluateTier(customerId);

        // Then
        assertThat(tier).isEqualTo(TierLevel.BRONZE);
        Optional<TierProgress> progress = tierProgressRepository.findByCustomerId(customerId);
        assertThat(progress).isPresent();
        assertThat(progress.get().getCurrentTier()).isEqualTo(TierLevel.BRONZE);
    }

    @Test
    void testRecordSpend_PromotesToSilver() {
        // Given
        String customerId = "01h3k4n5m6p7q8r9s0t1u2v3wa";
        tierService.evaluateTier(customerId); // Initialize

        // When - Spend 60,000 (above SILVER threshold of 50,000)
        tierService.recordSpend(customerId, new BigDecimal("60000"));

        // Then
        Optional<TierProgress> progress = tierProgressRepository.findByCustomerId(customerId);
        assertThat(progress).isPresent();
        assertThat(progress.get().getCurrentTier()).isEqualTo(TierLevel.SILVER);
        assertThat(progress.get().getAnnualSpend()).isEqualByComparingTo(new BigDecimal("60000"));
    }

    @Test
    void testRecordSpend_PromotesToGold() {
        // Given
        String customerId = "01h3k4n5m6p7q8r9s0t1u2v3wb";
        tierService.evaluateTier(customerId);

        // When - Spend 200,000 (above GOLD threshold of 150,000)
        tierService.recordSpend(customerId, new BigDecimal("200000"));

        // Then
        Optional<TierProgress> progress = tierProgressRepository.findByCustomerId(customerId);
        assertThat(progress).isPresent();
        assertThat(progress.get().getCurrentTier()).isEqualTo(TierLevel.GOLD);
    }

    @Test
    void testRecordSpend_PromotesToPlatinum() {
        // Given
        String customerId = "01h3k4n5m6p7q8r9s0t1u2v3wc";
        tierService.evaluateTier(customerId);

        // When - Spend 350,000 (above PLATINUM threshold of 300,000)
        tierService.recordSpend(customerId, new BigDecimal("350000"));

        // Then
        Optional<TierProgress> progress = tierProgressRepository.findByCustomerId(customerId);
        assertThat(progress).isPresent();
        assertThat(progress.get().getCurrentTier()).isEqualTo(TierLevel.PLATINUM);
    }

    @Test
    void testRecordSpend_MultipleSpends_Accumulates() {
        // Given
        String customerId = "01h3k4n5m6p7q8r9s0t1u2v3wd";
        tierService.evaluateTier(customerId);

        // When - Multiple spends that add up to Silver tier
        tierService.recordSpend(customerId, new BigDecimal("20000"));
        tierService.recordSpend(customerId, new BigDecimal("20000"));
        tierService.recordSpend(customerId, new BigDecimal("15000")); // Total: 55,000

        // Then
        Optional<TierProgress> progress = tierProgressRepository.findByCustomerId(customerId);
        assertThat(progress).isPresent();
        assertThat(progress.get().getCurrentTier()).isEqualTo(TierLevel.SILVER);
        assertThat(progress.get().getAnnualSpend()).isEqualByComparingTo(new BigDecimal("55000"));
    }

    @Test
    void testRecordPointsEarned_UpdatesMetrics() {
        // Given
        String customerId = "01h3k4n5m6p7q8r9s0t1u2v3we";
        tierService.evaluateTier(customerId);

        // When
        tierService.recordPointsEarned(customerId, 500L);
        tierService.recordPointsEarned(customerId, 300L);

        // Then
        Optional<TierProgress> progress = tierProgressRepository.findByCustomerId(customerId);
        assertThat(progress).isPresent();
        assertThat(progress.get().getPointsEarnedYtd()).isEqualTo(800L);
    }

    @Test
    void testGetTierProgress_ReturnsCorrectData() {
        // Given
        String customerId = "01h3k4n5m6p7q8r9s0t1u2v3wf";
        tierService.recordSpend(customerId, new BigDecimal("100000"));

        // When
        Optional<TierProgress> progress = tierService.getTierProgress(customerId);

        // Then
        assertThat(progress).isPresent();
        assertThat(progress.get().getCustomerId()).isEqualTo(customerId);
        assertThat(progress.get().getCurrentTier()).isEqualTo(TierLevel.SILVER);
        assertThat(progress.get().getLifetimeSpend()).isEqualByComparingTo(new BigDecimal("100000"));
    }
}
