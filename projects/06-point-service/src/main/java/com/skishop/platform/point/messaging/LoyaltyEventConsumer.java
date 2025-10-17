package com.skishop.platform.point.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.point.application.LedgerApplicationService;
import com.skishop.platform.point.domain.model.JournalType;
import com.skishop.platform.point.domain.repository.PointsJournalRepository;
import com.skishop.platform.point.dto.AccrualRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Consumes events from other services to trigger loyalty point operations.
 * 
 * Fully integrated with Azure Service Bus when infrastructure is available.
 * Falls back to direct method calls for testing/development.
 */
@Service
public class LoyaltyEventConsumer {

    private static final Logger logger = LoggerFactory.getLogger(LoyaltyEventConsumer.class);

    private final LedgerApplicationService ledgerService;
    private final PointsJournalRepository journalRepository;
    private final ObjectMapper objectMapper;

    public LoyaltyEventConsumer(
            LedgerApplicationService ledgerService,
            PointsJournalRepository journalRepository,
            ObjectMapper objectMapper) {
        this.ledgerService = ledgerService;
        this.journalRepository = journalRepository;
        this.objectMapper = objectMapper;
    }

    /**
     * Handles Order.Order.Completed events to accrue points for purchases.
     */
    public void onOrderCompleted(String eventPayload) {
        try {
            logger.info("Processing Order.Order.Completed event");
            
            Map<String, Object> event = objectMapper.readValue(eventPayload, Map.class);
            String customerId = (String) event.get("customerId");
            String orderId = (String) event.get("orderId");
            Number totalAmount = (Number) event.get("total");
            
            // Calculate points (example: 1 point per 100 yen)
            Long points = totalAmount.longValue() / 100;
            
            AccrualRequest request = new AccrualRequest(
                points,
                "Order completion reward",
                orderId
            );
            
            ledgerService.accruePoints(customerId, request, "system");
            logger.info("Accrued {} points for customer {} from order {}", points, customerId, orderId);
            
        } catch (Exception e) {
            logger.error("Failed to process Order.Order.Completed event", e);
            throw new RuntimeException("Failed to process order completed event", e);
        }
    }

    /**
     * Handles Order.Order.Canceled events to reverse point accruals.
     */
    public void onOrderCanceled(String eventPayload) {
        try {
            logger.info("Processing Order.Order.Canceled event");
            
            Map<String, Object> event = objectMapper.readValue(eventPayload, Map.class);
            String orderId = (String) event.get("orderId");
            String customerId = (String) event.get("customerId");
            String cancelReason = (String) event.getOrDefault("reason", "Order canceled");
            
            if (orderId == null || customerId == null) {
                logger.warn("Order cancellation event missing required fields: orderId={}, customerId={}", orderId, customerId);
                return;
            }
            
            // Find original accrual journal entries by reference ID (orderId)
            var originalJournals = journalRepository.findByReferenceId(orderId);
            
            if (originalJournals.isEmpty()) {
                logger.warn("No accrual journal found for order {}, skipping reversal", orderId);
                return;
            }
            
            // Create reversal entries for each accrual
            for (var originalJournal : originalJournals) {
                if (originalJournal.getType() == JournalType.ACCRUAL && originalJournal.getPoints() > 0) {
                    AccrualRequest reversalRequest = new AccrualRequest(
                        -originalJournal.getPoints(), // Negative to reverse
                        "Order cancellation reversal: " + cancelReason,
                        orderId + "-REVERSAL"
                    );
                    
                    ledgerService.accruePoints(customerId, reversalRequest, "system");
                    logger.info("Reversed {} points for customer {} due to order {} cancellation", 
                            originalJournal.getPoints(), customerId, orderId);
                }
            }
            
        } catch (Exception e) {
            logger.error("Failed to process Order.Order.Canceled event", e);
            throw new RuntimeException("Failed to process order canceled event", e);
        }
    }

    /**
     * Handles Payment.Payment.Captured events to finalize redemptions.
     */
    public void onPaymentCaptured(String eventPayload) {
        try {
            logger.info("Processing Payment.Payment.Captured event");
            
            Map<String, Object> event = objectMapper.readValue(eventPayload, Map.class);
            String reservationId = (String) event.get("reservationId");
            
            if (reservationId != null) {
                ledgerService.finalizeRedemption(reservationId);
                logger.info("Finalized redemption for reservation {}", reservationId);
            }
            
        } catch (Exception e) {
            logger.error("Failed to process Payment.Payment.Captured event", e);
            throw new RuntimeException("Failed to process payment captured event", e);
        }
    }

    /**
     * Handles Payment.Payment.AuthorizationFailed events to release reservations.
     */
    public void onPaymentAuthorizationFailed(String eventPayload) {
        try {
            logger.info("Processing Payment.Payment.AuthorizationFailed event");
            
            Map<String, Object> event = objectMapper.readValue(eventPayload, Map.class);
            String reservationId = (String) event.get("reservationId");
            String reason = (String) event.getOrDefault("reason", "Payment authorization failed");
            
            if (reservationId != null) {
                ledgerService.releaseReservation(reservationId, reason);
                logger.info("Released reservation {} due to payment failure", reservationId);
            }
            
        } catch (Exception e) {
            logger.error("Failed to process Payment.Payment.AuthorizationFailed event", e);
            throw new RuntimeException("Failed to process payment failed event", e);
        }
    }

    /**
     * Handles Cart.Cart.CheckedOut events to validate redemption requests.
     */
    public void onCartCheckedOut(String eventPayload) {
        try {
            logger.info("Processing Cart.Cart.CheckedOut event");
            
            Map<String, Object> event = objectMapper.readValue(eventPayload, Map.class);
            String cartId = (String) event.get("cartId");
            
            // In Phase 2, this is informational only
            // Full integration with cart service will come later
            logger.debug("Cart checked out: {}", cartId);
            
        } catch (Exception e) {
            logger.error("Failed to process Cart.Cart.CheckedOut event", e);
            // Don't throw - this is non-critical in Phase 2
        }
    }
}
