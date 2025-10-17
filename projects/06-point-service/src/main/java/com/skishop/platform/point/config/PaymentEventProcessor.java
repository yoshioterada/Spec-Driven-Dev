package com.skishop.platform.point.config;

import com.azure.messaging.servicebus.ServiceBusErrorContext;
import com.azure.messaging.servicebus.ServiceBusReceivedMessageContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.point.application.LedgerApplicationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Processes payment-related events from Azure Service Bus.
 * Handles Payment.Payment.Captured and Payment.Payment.AuthorizationFailed events.
 */
@Component
@ConditionalOnProperty(name = "azure.servicebus.connection-string")
public class PaymentEventProcessor {

    private static final Logger logger = LoggerFactory.getLogger(PaymentEventProcessor.class);
    private static final int MAX_RETRIES = 5;

    private final LedgerApplicationService ledgerService;
    private final ObjectMapper objectMapper;

    public PaymentEventProcessor(LedgerApplicationService ledgerService, ObjectMapper objectMapper) {
        this.ledgerService = ledgerService;
        this.objectMapper = objectMapper;
    }

    /**
     * Processes payment events from Service Bus.
     */
    public void processPaymentEvent(ServiceBusReceivedMessageContext context) {
        var message = context.getMessage();
        String eventType = message.getSubject();
        String messageBody = message.getBody().toString();
        String messageId = message.getMessageId();

        try {
            // Set correlation context
            String correlationId = message.getCorrelationId();
            if (correlationId != null) {
                MDC.put("correlationId", correlationId);
            }
            MDC.put("messageId", messageId);

            logger.info("Processing payment event: type={}, messageId={}", eventType, messageId);

            // Parse event envelope
            Map<String, Object> envelope = objectMapper.readValue(messageBody, Map.class);
            Map<String, Object> payload = (Map<String, Object>) envelope.get("payload");

            if (payload == null) {
                payload = envelope;
            }

            // Route to appropriate handler
            switch (eventType) {
                case "Payment.Payment.Captured" -> handlePaymentCaptured(payload);
                case "Payment.Payment.AuthorizationFailed" -> handlePaymentAuthorizationFailed(payload);
                default -> logger.warn("Unknown payment event type: {}", eventType);
            }

            context.complete();
            logger.info("Successfully processed payment event: type={}, messageId={}", eventType, messageId);

        } catch (Exception e) {
            logger.error("Failed to process payment event: type={}, messageId={}", eventType, messageId, e);
            
            int deliveryCount = (int) message.getDeliveryCount();
            if (deliveryCount >= MAX_RETRIES) {
                logger.error("Max retries exceeded for message {}, abandoning to DLQ", messageId);
                context.abandon();
            } else {
                logger.warn("Retrying message {} (attempt {}/{})", messageId, deliveryCount, MAX_RETRIES);
                context.abandon();
            }
        } finally {
            MDC.clear();
        }
    }

    /**
     * Handles Payment.Payment.Captured events to finalize redemptions.
     */
    private void handlePaymentCaptured(Map<String, Object> payload) {
        String reservationId = (String) payload.get("reservationId");
        
        if (reservationId != null) {
            ledgerService.finalizeRedemption(reservationId);
            logger.info("Finalized redemption for reservation {}", reservationId);
        } else {
            logger.debug("Payment captured event does not have reservationId, no redemption to finalize");
        }
    }

    /**
     * Handles Payment.Payment.AuthorizationFailed events to release reservations.
     */
    private void handlePaymentAuthorizationFailed(Map<String, Object> payload) {
        String reservationId = (String) payload.get("reservationId");
        String reason = (String) payload.getOrDefault("reason", "Payment authorization failed");
        
        if (reservationId != null) {
            ledgerService.releaseReservation(reservationId, reason);
            logger.info("Released reservation {} due to payment failure", reservationId);
        } else {
            logger.debug("Payment failed event does not have reservationId, no reservation to release");
        }
    }

    /**
     * Handles Service Bus processing errors.
     */
    public void processError(ServiceBusErrorContext context) {
        logger.error("Error processing payment event: namespace={}, entity={}, error={}",
            context.getFullyQualifiedNamespace(),
            context.getEntityPath(),
            context.getException().getMessage(),
            context.getException());
    }
}
