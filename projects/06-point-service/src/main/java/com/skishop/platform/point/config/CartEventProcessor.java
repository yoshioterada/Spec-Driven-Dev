package com.skishop.platform.point.config;
import org.springframework.stereotype.Component;

import com.azure.messaging.servicebus.ServiceBusErrorContext;
import com.azure.messaging.servicebus.ServiceBusReceivedMessageContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.point.domain.repository.PointsReservationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Processes cart-related events from Azure Service Bus.
 * Handles Cart.Cart.CheckedOut events for redemption validation.
 */
@Component
public class CartEventProcessor {

    private static final Logger logger = LoggerFactory.getLogger(CartEventProcessor.class);
    private static final int MAX_RETRIES = 5;

    private final ObjectMapper objectMapper;
    private final PointsReservationRepository reservationRepository;

    public CartEventProcessor(ObjectMapper objectMapper, PointsReservationRepository reservationRepository) {
        this.objectMapper = objectMapper;
        this.reservationRepository = reservationRepository;
    }

    public void processCartEvent(ServiceBusReceivedMessageContext context) {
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

            logger.info("Processing cart event: type={}, messageId={}", eventType, messageId);

            Map<String, Object> envelope = objectMapper.readValue(messageBody, Map.class);
            Map<String, Object> payload = (Map<String, Object>) envelope.getOrDefault("payload", envelope);

            if ("Cart.Cart.CheckedOut".equals(eventType)) {
                handleCartCheckedOut(payload);
            } else {
                logger.warn("Unknown cart event type: {}", eventType);
            }

            context.complete();

        } catch (Exception e) {
            logger.error("Failed to process cart event: type={}, messageId={}", eventType, messageId, e);
            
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

    private void handleCartCheckedOut(Map<String, Object> payload) {
        String cartId = (String) payload.get("cartId");
        String customerId = (String) payload.get("customerId");
        Object pointsToRedeemObj = payload.get("pointsToRedeem");
        String checkoutToken = (String) payload.get("checkoutToken");
        
        if (cartId == null || customerId == null) {
            logger.warn("Cart checkout event missing required fields: cartId={}, customerId={}", cartId, customerId);
            return;
        }
        
        // Validate if there are points being redeemed
        if (pointsToRedeemObj != null) {
            Long pointsToRedeem = ((Number) pointsToRedeemObj).longValue();
            
            // Verify that a reservation exists for this redemption
            var reservations = reservationRepository.findByCustomerIdAndStatus(
                customerId, 
                com.skishop.platform.point.domain.model.ReservationStatus.ACTIVE
            );
            
            boolean reservationFound = reservations.stream()
                .anyMatch(r -> r.getPoints().equals(pointsToRedeem));
            
            if (!reservationFound) {
                logger.warn("No active reservation found for cart {} customer {} points {}", 
                    cartId, customerId, pointsToRedeem);
            } else {
                logger.info("Validated redemption for cart {}: customer {} redeeming {} points", 
                    cartId, customerId, pointsToRedeem);
            }
        }
        
        logger.debug("Cart checked out: cartId={}, customerId={}, checkoutToken={}", 
            cartId, customerId, checkoutToken);
    }

    public void processError(ServiceBusErrorContext context) {
        logger.error("Error processing cart event: namespace={}, entity={}, error={}",
            context.getFullyQualifiedNamespace(),
            context.getEntityPath(),
            context.getException().getMessage(),
            context.getException());
    }
}
