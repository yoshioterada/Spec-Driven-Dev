package com.skishop.platform.point.application;

import com.skishop.platform.point.domain.model.JournalType;
import com.skishop.platform.point.domain.model.OutboxStatus;
import com.skishop.platform.point.domain.model.PointsBalance;
import com.skishop.platform.point.domain.model.PointsJournal;
import com.skishop.platform.point.domain.repository.OutboxEventRepository;
import com.skishop.platform.point.domain.repository.PointsBalanceRepository;
import com.skishop.platform.point.domain.repository.PointsJournalRepository;
import com.skishop.platform.point.dto.AccrualRequest;
import com.skishop.platform.point.dto.LoyaltyBalanceDto;
import com.skishop.platform.point.testing.PostgresTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class LedgerApplicationServiceTest extends PostgresTestContainer {

    @Autowired
    private LedgerApplicationService ledgerService;

    @Autowired
    private PointsBalanceRepository balanceRepository;

    @Autowired
    private PointsJournalRepository journalRepository;

    @Autowired
    private OutboxEventRepository outboxRepository;

    private String testCustomerId;

    @BeforeEach
    void setup() {
        testCustomerId = "01h3k4n5m6p7q8r9s0t1u2v3w4";
    }

    @Test
    void testAccruePoints_CreatesBalanceAndJournal() {
        // Given
        AccrualRequest request = new AccrualRequest(100L, "Test accrual", "REF-001");

        // When
        ledgerService.accruePoints(testCustomerId, request, "test-user");

        // Then
        Optional<PointsBalance> balance = balanceRepository.findByCustomerId(testCustomerId);
        assertThat(balance).isPresent();
        assertThat(balance.get().getAvailablePoints()).isEqualTo(100L);
        assertThat(balance.get().getReservedPoints()).isEqualTo(0L);

        // Verify journal entry was created
        assertThat(journalRepository.findByReferenceId("REF-001")).isNotEmpty();
        
        // Verify outbox event was created
        assertThat(outboxRepository.findByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING))
                .isNotEmpty();
    }

    @Test
    void testGetBalance_ReturnsCorrectBalance() {
        // Given
        AccrualRequest request = new AccrualRequest(200L, "Initial points", null);
        ledgerService.accruePoints(testCustomerId, request, "test-user");

        // When
        Optional<LoyaltyBalanceDto> result = ledgerService.getBalance(testCustomerId);

        // Then
        assertThat(result).isPresent();
        assertThat(result.get().getAvailablePoints()).isEqualTo(200L);
        assertThat(result.get().getCustomerId()).isEqualTo(testCustomerId);
    }

    @Test
    void testAccruePoints_MultipleAccruals_AccumulatesCorrectly() {
        // Given
        AccrualRequest request1 = new AccrualRequest(100L, "First accrual", "REF-001");
        AccrualRequest request2 = new AccrualRequest(50L, "Second accrual", "REF-002");

        // When
        ledgerService.accruePoints(testCustomerId, request1, "test-user");
        ledgerService.accruePoints(testCustomerId, request2, "test-user");

        // Then
        Optional<PointsBalance> balance = balanceRepository.findByCustomerId(testCustomerId);
        assertThat(balance).isPresent();
        assertThat(balance.get().getAvailablePoints()).isEqualTo(150L);
    }

    @Test
    void testGetBalance_NonExistentCustomer_ReturnsEmpty() {
        // When
        Optional<LoyaltyBalanceDto> result = ledgerService.getBalance("nonexistent");

        // Then
        assertThat(result).isEmpty();
    }
}
