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
 * Processes campaign-related events from Azure Service Bus.
 * Handles Campaign.Coupon.Issued events.
 */
@Component
@ConditionalOnProperty(name = "azure.servicebus.connection-string")
public class CampaignEventProcessor {

    private static final Logger logger = LoggerFactory.getLogger(CampaignEventProcessor.class);
    private static final int MAX_RETRIES = 5;

    private final ObjectMapper objectMapper;

    public CampaignEventProcessor(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public void processCampaignEvent(ServiceBusReceivedMessageContext context) {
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

            logger.info("Processing campaign event: type={}, messageId={}", eventType, messageId);

            Map<String, Object> envelope = objectMapper.readValue(messageBody, Map.class);
            Map<String, Object> payload = (Map<String, Object>) envelope.getOrDefault("payload", envelope);

            if ("Campaign.Coupon.Issued".equals(eventType)) {
                handleCouponIssued(payload);
            } else {
                logger.warn("Unknown campaign event type: {}", eventType);
            }

            context.complete();

        } catch (Exception e) {
            logger.error("Failed to process campaign event: type={}, messageId={}", eventType, messageId, e);
            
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

    private void handleCouponIssued(Map<String, Object> payload) {
        String campaignId = (String) payload.get("campaignId");
        String customerId = (String) payload.get("customerId");
        // Bonus points logic to be implemented in phase 3
        logger.info("Coupon issued for campaign {}, customer {}", campaignId, customerId);
    }

    public void processError(ServiceBusErrorContext context) {
        logger.error("Error processing campaign event: namespace={}, entity={}, error={}",
            context.getFullyQualifiedNamespace(),
            context.getEntityPath(),
            context.getException().getMessage(),
            context.getException());
    }
}
