package com.skishop.platform.point.config;

import com.azure.messaging.servicebus.ServiceBusErrorContext;
import com.azure.messaging.servicebus.ServiceBusReceivedMessageContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Processes return-related events from Azure Service Bus.
 * Handles Return.RMA.Closed events.
 */
@Component
@ConditionalOnProperty(name = "azure.servicebus.connection-string")
public class ReturnEventProcessor {

    private static final Logger logger = LoggerFactory.getLogger(ReturnEventProcessor.class);
    private static final int MAX_RETRIES = 5;

    private final ObjectMapper objectMapper;

    public ReturnEventProcessor(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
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
        // Point adjustment logic to be implemented in phase 3
        logger.info("Return closed for order {}, customer {}", orderId, customerId);
    }

    public void processError(ServiceBusErrorContext context) {
        logger.error("Error processing return event: namespace={}, entity={}, error={}",
            context.getFullyQualifiedNamespace(),
            context.getEntityPath(),
            context.getException().getMessage(),
            context.getException());
    }
}
