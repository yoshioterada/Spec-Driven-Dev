package com.skishop.platform.coupon.messaging;

import com.skishop.platform.coupon.application.RedemptionApplicationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class OrderEventConsumer {

    private static final Logger logger = LoggerFactory.getLogger(OrderEventConsumer.class);

    private final RedemptionApplicationService redemptionService;
    private final ObjectMapper objectMapper;

    public OrderEventConsumer(RedemptionApplicationService redemptionService,
                             ObjectMapper objectMapper) {
        this.redemptionService = redemptionService;
        this.objectMapper = objectMapper;
    }

    public void handleOrderCanceled(String eventPayload) {
        try {
            logger.info("Processing Order.Canceled event");
            
            JsonNode event = objectMapper.readTree(eventPayload);
            String orderId = event.get("orderId").asText();

            redemptionService.reverseRedemption(orderId);
            logger.info("Redemption reversed for canceled order: {}", orderId);
        } catch (Exception e) {
            logger.error("Failed to process Order.Canceled event", e);
            // In production, this would go to DLQ after retries
        }
    }
}
