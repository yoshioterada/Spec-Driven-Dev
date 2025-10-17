package com.skishop.platform.point.config;
import org.springframework.stereotype.Component;

import com.azure.messaging.servicebus.ServiceBusErrorContext;
import com.azure.messaging.servicebus.ServiceBusReceivedMessageContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.point.application.LedgerApplicationService;
import com.skishop.platform.point.dto.AccrualRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Processes campaign-related events from Azure Service Bus.
 * Handles Campaign.Coupon.Issued events for promotional point bonuses.
 */
@Component
public class CampaignEventProcessor {

    private static final Logger logger = LoggerFactory.getLogger(CampaignEventProcessor.class);
    private static final int MAX_RETRIES = 5;

    private final ObjectMapper objectMapper;
    private final LedgerApplicationService ledgerService;
    
    @Value("${loyalty.features.bonus-campaigns-enabled:false}")
    private boolean bonusCampaignsEnabled;

    public CampaignEventProcessor(ObjectMapper objectMapper, LedgerApplicationService ledgerService) {
        this.objectMapper = objectMapper;
        this.ledgerService = ledgerService;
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
        Object bonusPointsObj = payload.get("bonusPoints");
        
        if (campaignId == null || customerId == null) {
            logger.warn("Coupon issued event missing required fields: campaignId={}, customerId={}", campaignId, customerId);
            return;
        }
        
        // Check if bonus campaigns feature is enabled
        if (!bonusCampaignsEnabled) {
            logger.debug("Bonus campaigns feature disabled, skipping bonus points for campaign {}", campaignId);
            return;
        }
        
        // Award bonus points if specified in the event
        if (bonusPointsObj != null) {
            Long bonusPoints = ((Number) bonusPointsObj).longValue();
            
            if (bonusPoints > 0) {
                AccrualRequest bonusRequest = new AccrualRequest(
                    bonusPoints,
                    "Campaign bonus points for " + campaignId,
                    campaignId
                );
                
                ledgerService.accruePoints(customerId, bonusRequest, "system");
                logger.info("Awarded {} bonus points to customer {} for campaign {}", 
                    bonusPoints, customerId, campaignId);
            }
        }
        
        logger.info("Processed coupon issued for campaign {}, customer {}", campaignId, customerId);
    }

    public void processError(ServiceBusErrorContext context) {
        logger.error("Error processing campaign event: namespace={}, entity={}, error={}",
            context.getFullyQualifiedNamespace(),
            context.getEntityPath(),
            context.getException().getMessage(),
            context.getException());
    }
}
