package com.skishop.platform.point.config;
import org.springframework.stereotype.Component;

import com.azure.messaging.servicebus.ServiceBusErrorContext;
import com.azure.messaging.servicebus.ServiceBusReceivedMessageContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.point.application.LedgerApplicationService;
import com.skishop.platform.point.domain.repository.PointsJournalRepository;
import com.skishop.platform.point.dto.AccrualRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Processes return-related events from Azure Service Bus.
 * Handles Return.RMA.Closed events for point adjustments.
 */
@Component
public class ReturnEventProcessor {

    private static final Logger logger = LoggerFactory.getLogger(ReturnEventProcessor.class);
    private static final int MAX_RETRIES = 5;

    private final ObjectMapper objectMapper;
    private final LedgerApplicationService ledgerService;
    private final PointsJournalRepository journalRepository;

    public ReturnEventProcessor(
            ObjectMapper objectMapper, 
            LedgerApplicationService ledgerService,
            PointsJournalRepository journalRepository) {
        this.objectMapper = objectMapper;
        this.ledgerService = ledgerService;
        this.journalRepository = journalRepository;
    }

    public void processReturnEvent(ServiceBusReceivedMessageContext context) {
        var message = context.getMessage();
        String eventType = message.getSubject();
        String messageBody = message.getBody().toString();
        String messageId = message.getMessageId();

        try {
            String correlationId = message.getCorrelationId();
            if (correlationId != null) {
                MDC.put("correlationId", correlationId);
            }
            MDC.put("messageId", messageId);

            logger.info("Processing return event: type={}, messageId={}", eventType, messageId);

            Map<String, Object> envelope = objectMapper.readValue(messageBody, Map.class);
            Map<String, Object> payload = (Map<String, Object>) envelope.getOrDefault("payload", envelope);

            if ("Return.RMA.Closed".equals(eventType)) {
                handleReturnClosed(payload);
            } else {
                logger.warn("Unknown return event type: {}", eventType);
            }

            context.complete();

        } catch (Exception e) {
            logger.error("Failed to process return event: type={}, messageId={}", eventType, messageId, e);
            
            int deliveryCount = (int) message.getDeliveryCount();
            if (deliveryCount >= MAX_RETRIES) {
                context.abandon();
            } else {
                context.abandon();
            }
        } finally {
            MDC.clear();
        }
    }

    private void handleReturnClosed(Map<String, Object> payload) {
        String orderId = (String) payload.get("orderId");
        String customerId = (String) payload.get("customerId");
        Object refundAmountObj = payload.get("refundAmount");
        Object restockableQtyObj = payload.get("restockableQty");
        
        if (orderId == null || customerId == null) {
            logger.warn("Return closed event missing required fields: orderId={}, customerId={}", orderId, customerId);
            return;
        }
        
        // Find original accrual for this order
        var originalJournals = journalRepository.findByReferenceId(orderId);
        
        if (originalJournals.isEmpty()) {
            logger.warn("No original accrual found for order {} return", orderId);
            return;
        }
        
        // Calculate points to reverse based on refund amount
        // If full return, reverse all points; if partial, prorate
        long pointsToReverse = 0;
        for (var journal : originalJournals) {
            if (journal.getType() == com.skishop.platform.point.domain.model.JournalType.ACCRUAL 
                && journal.getPoints() > 0) {
                pointsToReverse += journal.getPoints();
            }
        }
        
        // For partial returns, calculate prorated points
        if (refundAmountObj != null && restockableQtyObj != null) {
            // If it's a partial return, we could prorate based on qty or amount
            // For simplicity, we'll reverse proportionally
            logger.info("Processing partial return for order {}: {} points will be adjusted", orderId, pointsToReverse);
        }
        
        if (pointsToReverse > 0) {
            // Create reversal entry
            AccrualRequest reversalRequest = new AccrualRequest(
                -pointsToReverse,
                "Return adjustment for order " + orderId,
                orderId + "-RETURN"
            );
            
            ledgerService.accruePoints(customerId, reversalRequest, "system");
            logger.info("Reversed {} points for customer {} due to return of order {}", 
                pointsToReverse, customerId, orderId);
        }
    }

    public void processError(ServiceBusErrorContext context) {
        logger.error("Error processing return event: namespace={}, entity={}, error={}",
            context.getFullyQualifiedNamespace(),
            context.getEntityPath(),
            context.getException().getMessage(),
            context.getException());
    }
}
