package com.skishop.platform.point.application;

import com.skishop.platform.point.domain.model.OutboxStatus;
import com.skishop.platform.point.domain.model.PointsBalance;
import com.skishop.platform.point.domain.model.PointsReservation;
import com.skishop.platform.point.domain.model.ReservationStatus;
import com.skishop.platform.point.domain.repository.OutboxEventRepository;
import com.skishop.platform.point.domain.repository.PointsBalanceRepository;
import com.skishop.platform.point.domain.repository.PointsReservationRepository;
import com.skishop.platform.point.dto.AccrualRequest;
import com.skishop.platform.point.dto.RedemptionRequest;
import com.skishop.platform.point.dto.RedemptionTokenDto;
import com.skishop.platform.point.testing.PostgresTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RedemptionSagaTest extends PostgresTestContainer {

    @Autowired
    private LedgerApplicationService ledgerService;

    @Autowired
    private PointsBalanceRepository balanceRepository;

    @Autowired
    private PointsReservationRepository reservationRepository;

    @Autowired
    private OutboxEventRepository outboxRepository;

    private String testCustomerId;

    @BeforeEach
    void setup() {
        testCustomerId = "01h3k4n5m6p7q8r9s0t1u2v3w4";
        
        // Give customer initial points
        AccrualRequest accrual = new AccrualRequest(1000L, "Initial points", "SETUP-001");
        ledgerService.accruePoints(testCustomerId, accrual, "test-setup");
    }

    @Test
    void testReservePoints_Success() {
        // Given
        RedemptionRequest request = new RedemptionRequest(300L, "CART-123", 1800);

        // When
        RedemptionTokenDto token = ledgerService.reservePoints(testCustomerId, request);

        // Then
        assertThat(token).isNotNull();
        assertThat(token.getReservationId()).isNotNull();
        assertThat(token.getPoints()).isEqualTo(300L);
        assertThat(token.getExpiresAt()).isNotNull();

        // Verify balance updated
        Optional<PointsBalance> balance = balanceRepository.findByCustomerId(testCustomerId);
        assertThat(balance).isPresent();
        assertThat(balance.get().getAvailablePoints()).isEqualTo(700L);
        assertThat(balance.get().getReservedPoints()).isEqualTo(300L);

        // Verify reservation created
        Optional<PointsReservation> reservation = reservationRepository.findById(token.getReservationId());
        assertThat(reservation).isPresent();
        assertThat(reservation.get().getStatus()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(reservation.get().getPoints()).isEqualTo(300L);

        // Verify outbox event created
        assertThat(outboxRepository.findByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING))
                .hasSizeGreaterThan(0);
    }

    @Test
    void testReservePoints_InsufficientBalance() {
        // Given
        RedemptionRequest request = new RedemptionRequest(2000L, "CART-456", 1800);

        // When / Then
        assertThatThrownBy(() -> ledgerService.reservePoints(testCustomerId, request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Insufficient points");
    }

    @Test
    void testReleaseReservation_Success() {
        // Given - First reserve points
        RedemptionRequest request = new RedemptionRequest(300L, "CART-789", 1800);
        RedemptionTokenDto token = ledgerService.reservePoints(testCustomerId, request);

        // When - Release reservation
        ledgerService.releaseReservation(token.getReservationId(), "Payment failed");

        // Then - Verify balance restored
        Optional<PointsBalance> balance = balanceRepository.findByCustomerId(testCustomerId);
        assertThat(balance).isPresent();
        assertThat(balance.get().getAvailablePoints()).isEqualTo(1000L);
        assertThat(balance.get().getReservedPoints()).isEqualTo(0L);

        // Verify reservation released
        Optional<PointsReservation> reservation = reservationRepository.findById(token.getReservationId());
        assertThat(reservation).isPresent();
        assertThat(reservation.get().getStatus()).isEqualTo(ReservationStatus.RELEASED);
        assertThat(reservation.get().getReleaseReason()).isEqualTo("Payment failed");
    }

    @Test
    void testFinalizeRedemption_Success() {
        // Given - First reserve points
        RedemptionRequest request = new RedemptionRequest(300L, "CART-999", 1800);
        RedemptionTokenDto token = ledgerService.reservePoints(testCustomerId, request);

        // When - Finalize redemption (simulating successful payment)
        ledgerService.finalizeRedemption(token.getReservationId());

        // Then - Verify reservation finalized
        Optional<PointsReservation> reservation = reservationRepository.findById(token.getReservationId());
        assertThat(reservation).isPresent();
        assertThat(reservation.get().getStatus()).isEqualTo(ReservationStatus.FINALIZED);
        assertThat(reservation.get().getFinalizedAt()).isNotNull();

        // Verify reserved points decremented
        Optional<PointsBalance> balance = balanceRepository.findByCustomerId(testCustomerId);
        assertThat(balance).isPresent();
        assertThat(balance.get().getAvailablePoints()).isEqualTo(700L);
        assertThat(balance.get().getReservedPoints()).isEqualTo(0L);
    }

    @Test
    void testRedemptionSaga_HappyPath() {
        // Given
        RedemptionRequest request = new RedemptionRequest(500L, "CART-HAPPY", 1800);

        // Step 1: Reserve points
        RedemptionTokenDto token = ledgerService.reservePoints(testCustomerId, request);
        assertThat(token.getPoints()).isEqualTo(500L);

        // Step 2: Verify balance state during reservation
        Optional<PointsBalance> balanceDuringReservation = balanceRepository.findByCustomerId(testCustomerId);
        assertThat(balanceDuringReservation.get().getAvailablePoints()).isEqualTo(500L);
        assertThat(balanceDuringReservation.get().getReservedPoints()).isEqualTo(500L);

        // Step 3: Finalize redemption (payment successful)
        ledgerService.finalizeRedemption(token.getReservationId());

        // Step 4: Verify final state
        Optional<PointsBalance> finalBalance = balanceRepository.findByCustomerId(testCustomerId);
        assertThat(finalBalance.get().getAvailablePoints()).isEqualTo(500L);
        assertThat(finalBalance.get().getReservedPoints()).isEqualTo(0L);

        Optional<PointsReservation> finalReservation = reservationRepository.findById(token.getReservationId());
        assertThat(finalReservation.get().getStatus()).isEqualTo(ReservationStatus.FINALIZED);
    }

    @Test
    void testRedemptionSaga_CompensationPath() {
        // Given
        RedemptionRequest request = new RedemptionRequest(400L, "CART-FAIL", 1800);

        // Step 1: Reserve points
        RedemptionTokenDto token = ledgerService.reservePoints(testCustomerId, request);

        // Step 2: Verify reservation active
        Optional<PointsBalance> balanceDuringReservation = balanceRepository.findByCustomerId(testCustomerId);
        assertThat(balanceDuringReservation.get().getAvailablePoints()).isEqualTo(600L);
        assertThat(balanceDuringReservation.get().getReservedPoints()).isEqualTo(400L);

        // Step 3: Payment fails, release reservation (compensation)
        ledgerService.releaseReservation(token.getReservationId(), "Payment authorization failed");

        // Step 4: Verify compensation complete
        Optional<PointsBalance> finalBalance = balanceRepository.findByCustomerId(testCustomerId);
        assertThat(finalBalance.get().getAvailablePoints()).isEqualTo(1000L);
        assertThat(finalBalance.get().getReservedPoints()).isEqualTo(0L);

        Optional<PointsReservation> finalReservation = reservationRepository.findById(token.getReservationId());
        assertThat(finalReservation.get().getStatus()).isEqualTo(ReservationStatus.RELEASED);
        assertThat(finalReservation.get().getReleaseReason()).contains("Payment authorization failed");
    }
}
