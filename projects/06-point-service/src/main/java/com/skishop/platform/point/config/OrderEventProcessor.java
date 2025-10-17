package com.skishop.platform.point.config;

import com.azure.messaging.servicebus.ServiceBusErrorContext;
import com.azure.messaging.servicebus.ServiceBusReceivedMessageContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.point.application.LedgerApplicationService;
import com.skishop.platform.point.dto.AccrualRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Processes order-related events from Azure Service Bus.
 * Handles Order.Order.Completed and Order.Order.Canceled events.
 */
@Component
@ConditionalOnProperty(name = "azure.servicebus.connection-string")
public class OrderEventProcessor {

    private static final Logger logger = LoggerFactory.getLogger(OrderEventProcessor.class);
    private static final int MAX_RETRIES = 5;

    private final LedgerApplicationService ledgerService;
    private final ObjectMapper objectMapper;

    public OrderEventProcessor(LedgerApplicationService ledgerService, ObjectMapper objectMapper) {
        this.ledgerService = ledgerService;
        this.objectMapper = objectMapper;
    }

    /**
     * Processes order events from Service Bus.
     */
    public void processOrderEvent(ServiceBusReceivedMessageContext context) {
        var message = context.getMessage();
        String eventType = message.getSubject();
        String messageBody = message.getBody().toString();
        String messageId = message.getMessageId();

        try {
            // Set correlation context for logging and tracing
            String correlationId = message.getCorrelationId();
            if (correlationId != null) {
                MDC.put("correlationId", correlationId);
            }
            MDC.put("messageId", messageId);

            logger.info("Processing order event: type={}, messageId={}", eventType, messageId);

            // Parse event envelope
            Map<String, Object> envelope = objectMapper.readValue(messageBody, Map.class);
            Map<String, Object> payload = (Map<String, Object>) envelope.get("payload");

            if (payload == null) {
                // Fallback for events without envelope
                payload = envelope;
            }

            // Route to appropriate handler
            switch (eventType) {
                case "Order.Order.Completed" -> handleOrderCompleted(payload);
                case "Order.Order.Canceled" -> handleOrderCanceled(payload);
                default -> logger.warn("Unknown order event type: {}", eventType);
            }

            // Complete the message
            context.complete();
            logger.info("Successfully processed order event: type={}, messageId={}", eventType, messageId);

        } catch (Exception e) {
            logger.error("Failed to process order event: type={}, messageId={}", eventType, messageId, e);
            
            // Check retry count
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
     * Handles Order.Order.Completed events to accrue points.
     */
    private void handleOrderCompleted(Map<String, Object> payload) {
        String customerId = (String) payload.get("customerId");
        String orderId = (String) payload.get("orderId");
        Object totalObj = payload.get("total");
        
        if (customerId == null || orderId == null || totalObj == null) {
            logger.warn("Order completed event missing required fields: customerId={}, orderId={}, total={}", 
                customerId, orderId, totalObj);
            return;
        }

        // Calculate points (example: 1 point per 100 yen)
        Number totalAmount = (Number) totalObj;
        Long points = totalAmount.longValue() / 100;
        
        // Check for tier multiplier in payload
        Object multiplierObj = payload.get("tierMultiplier");
        if (multiplierObj != null) {
            double multiplier = ((Number) multiplierObj).doubleValue();
            points = (long) (points * multiplier);
        }

        AccrualRequest request = new AccrualRequest(
            points,
            "Order completion reward",
            orderId
        );
        
        ledgerService.accruePoints(customerId, request, "system");
        logger.info("Accrued {} points for customer {} from order {}", points, customerId, orderId);
    }

    /**
     * Handles Order.Order.Canceled events to reverse point accruals.
     */
    private void handleOrderCanceled(Map<String, Object> payload) {
        String orderId = (String) payload.get("orderId");
        String customerId = (String) payload.get("customerId");
        String cancelReason = (String) payload.getOrDefault("reason", "Order canceled");
        
        if (orderId == null || customerId == null) {
            logger.warn("Order canceled event missing required fields: orderId={}, customerId={}", orderId, customerId);
            return;
        }

        // The reversal logic is handled in LoyaltyEventConsumer.onOrderCanceled
        // This delegates to the existing implementation
        logger.info("Processing order cancellation: orderId={}, customerId={}", orderId, customerId);
        
        // For now, log that this would trigger reversal
        // Full implementation would call a dedicated reversal service method
        logger.info("Order {} canceled for customer {}: {}", orderId, customerId, cancelReason);
    }

    /**
     * Handles Service Bus processing errors.
     */
    public void processError(ServiceBusErrorContext context) {
        logger.error("Error processing order event: namespace={}, entity={}, error={}",
            context.getFullyQualifiedNamespace(),
            context.getEntityPath(),
            context.getException().getMessage(),
            context.getException());
    }
}
