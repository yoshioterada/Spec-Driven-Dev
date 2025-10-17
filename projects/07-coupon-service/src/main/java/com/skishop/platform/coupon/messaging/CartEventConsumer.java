package com.skishop.platform.coupon.messaging;

import com.skishop.platform.coupon.application.RedemptionApplicationService;
import com.skishop.platform.coupon.dto.RedeemCouponRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class CartEventConsumer {

    private static final Logger logger = LoggerFactory.getLogger(CartEventConsumer.class);

    private final RedemptionApplicationService redemptionService;
    private final ObjectMapper objectMapper;

    public CartEventConsumer(RedemptionApplicationService redemptionService,
                            ObjectMapper objectMapper) {
        this.redemptionService = redemptionService;
        this.objectMapper = objectMapper;
    }

    public void handleCartCheckedOut(String eventPayload) {
        try {
            logger.info("Processing Cart.CheckedOut event");
            
            JsonNode event = objectMapper.readTree(eventPayload);
            
            // Extract applied coupons from the event
            if (event.has("appliedCoupons") && event.get("appliedCoupons").isArray()) {
                for (JsonNode couponNode : event.get("appliedCoupons")) {
                    String couponCode = couponNode.get("code").asText();
                    String customerId = event.get("customerId").asText();
                    String orderId = event.has("orderId") ? event.get("orderId").asText() : event.get("cartId").asText();
                    BigDecimal discountValue = new BigDecimal(couponNode.get("discountValue").asText());

                    RedeemCouponRequest request = new RedeemCouponRequest(
                        couponCode,
                        customerId,
                        orderId,
                        discountValue
                    );

                    redemptionService.redeemCoupon(request);
                    logger.info("Coupon redeemed from cart checkout: {}", couponCode);
                }
            }
        } catch (Exception e) {
            logger.error("Failed to process Cart.CheckedOut event", e);
            // In production, this would go to DLQ after retries
        }
    }
}
