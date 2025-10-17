package com.skishop.platform.support.infrastructure.messaging;

import com.skishop.platform.support.config.TestSecurityConfig;
import com.skishop.platform.support.domain.entity.SupportCase;
import com.skishop.platform.support.domain.repository.SupportCaseRepository;
import com.skishop.platform.support.domain.valueobject.CaseStatus;
import com.skishop.platform.support.infrastructure.messaging.events.*;
import com.skishop.platform.support.infrastructure.messaging.listener.SupportEventListener;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test for event listener functionality.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestSecurityConfig.class)
class SupportEventListenerIntegrationTest {

    @Autowired
    private SupportEventListener eventListener;

    @Autowired
    private SupportCaseRepository caseRepository;

    @BeforeEach
    void setUp() {
        // Clean up any existing test data
        caseRepository.deleteAll();
    }

    @Test
    void shouldCreateCaseOnShipmentException() {
        // Given
        FulfillmentShipmentExceptionEvent event = new FulfillmentShipmentExceptionEvent(
            "evt-001",
            "Fulfillment.Shipment.ExceptionRaised",
            Instant.now(),
            "ship-123",
            "order-456",
            "user-hash-789",
            "DELAYED",
            "Weather delay at distribution center",
            "DHL",
            "+2 days",
            "corr-001"
        );

        // When
        eventListener.onShipmentException(event);

        // Then
        Optional<SupportCase> createdCase = caseRepository.findByShipmentId("ship-123");
        assertThat(createdCase).isPresent();
        assertThat(createdCase.get().getStatus()).isEqualTo(CaseStatus.OPEN);
        assertThat(createdCase.get().getCategory()).isEqualTo("delivery-exception");
        assertThat(createdCase.get().getShipmentId()).isEqualTo("ship-123");
        assertThat(createdCase.get().getOrderId()).isEqualTo("order-456");
    }

    @Test
    void shouldCreateCaseOnRmaCreated() {
        // Given
        ReturnRmaCreatedEvent event = new ReturnRmaCreatedEvent(
            "evt-002",
            "Return.RMA.Created",
            Instant.now(),
            "rma-789",
            "order-456",
            "user-hash-789",
            "SIZE_ISSUE",
            "Ski boots don't fit properly",
            "corr-002"
        );

        // When
        eventListener.onRmaCreated(event);

        // Then
        Optional<SupportCase> createdCase = caseRepository.findByRmaId("rma-789");
        assertThat(createdCase).isPresent();
        assertThat(createdCase.get().getStatus()).isEqualTo(CaseStatus.OPEN);
        assertThat(createdCase.get().getCategory()).isEqualTo("product-return");
        assertThat(createdCase.get().getRmaId()).isEqualTo("rma-789");
    }

    @Test
    void shouldCloseCaseOnRmaApproved() {
        // Given - create a case first
        ReturnRmaCreatedEvent createEvent = new ReturnRmaCreatedEvent(
            "evt-003",
            "Return.RMA.Created",
            Instant.now(),
            "rma-999",
            "order-789",
            "user-hash-999",
            "DEFECT",
            "Product defective",
            "corr-003"
        );
        eventListener.onRmaCreated(createEvent);

        // When - approve the RMA
        ReturnRmaApprovedEvent approveEvent = new ReturnRmaApprovedEvent(
            "evt-004",
            "Return.RMA.Approved",
            Instant.now(),
            "rma-999",
            "APPROVED",
            "Full refund",
            "corr-004"
        );
        eventListener.onRmaApproved(approveEvent);

        // Then
        Optional<SupportCase> updatedCase = caseRepository.findByRmaId("rma-999");
        assertThat(updatedCase).isPresent();
        assertThat(updatedCase.get().getStatus()).isEqualTo(CaseStatus.CLOSED);
        assertThat(updatedCase.get().getNotes()).hasSizeGreaterThan(0);
    }

    @Test
    void shouldEscalateCaseOnRefundFailed() {
        // Given - create a case with order
        ReturnRmaCreatedEvent createEvent = new ReturnRmaCreatedEvent(
            "evt-005",
            "Return.RMA.Created",
            Instant.now(),
            "rma-111",
            "order-111",
            "user-hash-111",
            "DEFECT",
            "Defective item",
            "corr-005"
        );
        eventListener.onRmaCreated(createEvent);

        String caseId = caseRepository.findByRmaId("rma-111").get().getCaseId();
        int initialEscalationLevel = caseRepository.findById(caseId).get().getEscalationLevel();

        // When - refund fails
        PaymentRefundFailedEvent refundEvent = new PaymentRefundFailedEvent(
            "evt-006",
            "Payment.Payment.RefundFailed",
            Instant.now(),
            "pay-111",
            "order-111",
            "user-hash-111",
            "Insufficient funds",
            "24 hours",
            "corr-006"
        );
        eventListener.onRefundFailed(refundEvent);

        // Then
        Optional<SupportCase> escalatedCase = caseRepository.findByOrderId("order-111");
        assertThat(escalatedCase).isPresent();
        assertThat(escalatedCase.get().getEscalationLevel()).isGreaterThan(initialEscalationLevel);
        assertThat(escalatedCase.get().getStatus()).isEqualTo(CaseStatus.ESCALATED);
    }

    @Test
    void shouldNotDuplicateCaseOnReprocessing() {
        // Given
        FulfillmentShipmentExceptionEvent event = new FulfillmentShipmentExceptionEvent(
            "evt-007",
            "Fulfillment.Shipment.ExceptionRaised",
            Instant.now(),
            "ship-777",
            "order-777",
            "user-hash-777",
            "DELAYED",
            "Delay",
            "FedEx",
            "+1 day",
            "corr-007"
        );

        // When - process the same event twice
        eventListener.onShipmentException(event);
        eventListener.onShipmentException(event);

        // Then - only one case should exist
        long caseCount = caseRepository.findAll().stream()
            .filter(c -> "ship-777".equals(c.getShipmentId()))
            .count();
        assertThat(caseCount).isEqualTo(1);
    }
}
