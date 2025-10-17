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
 * Processes feature flag events from Azure Service Bus.
 * Handles FeatureFlag.Updated events.
 */
@Component
@ConditionalOnProperty(name = "azure.servicebus.connection-string")
public class FeatureFlagEventProcessor {

    private static final Logger logger = LoggerFactory.getLogger(FeatureFlagEventProcessor.class);
    private static final int MAX_RETRIES = 5;

    private final ObjectMapper objectMapper;

    public FeatureFlagEventProcessor(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public void processFeatureFlagEvent(ServiceBusReceivedMessageContext context) {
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

            logger.info("Processing feature flag event: type={}, messageId={}", eventType, messageId);

            Map<String, Object> envelope = objectMapper.readValue(messageBody, Map.class);
            Map<String, Object> payload = (Map<String, Object>) envelope.getOrDefault("payload", envelope);

            if ("FeatureFlag.Updated".equals(eventType)) {
                handleFeatureFlagUpdated(payload);
            } else {
                logger.warn("Unknown feature flag event type: {}", eventType);
            }

            context.complete();

        } catch (Exception e) {
            logger.error("Failed to process feature flag event: type={}, messageId={}", eventType, messageId, e);
            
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

    private void handleFeatureFlagUpdated(Map<String, Object> payload) {
        String flagKey = (String) payload.get("flagKey");
        Object value = payload.get("value");
        // Flag cache refresh logic to be implemented in phase 3
        logger.info("Feature flag updated: key={}, value={}", flagKey, value);
    }

    public void processError(ServiceBusErrorContext context) {
        logger.error("Error processing feature flag event: namespace={}, entity={}, error={}",
            context.getFullyQualifiedNamespace(),
            context.getEntityPath(),
            context.getException().getMessage(),
            context.getException());
    }
}
