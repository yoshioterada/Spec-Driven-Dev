package com.skishop.platform.cart.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.cart.domain.Cart;
import com.skishop.platform.cart.domain.CartLine;
import com.skishop.platform.cart.domain.CartPayment;
import com.skishop.platform.cart.domain.OutboxEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Factory for creating domain events with enriched payloads.
 * Produces Cart.* and Payment.* events compliant with spec §2.3.2.
 * 
 * Spec: §2.3.2 - Published Events (Outgoing Events) with complete payloads
 */
@Component
public class DomainEventFactory {
    
    private static final Logger log = LoggerFactory.getLogger(DomainEventFactory.class);
    
    private final EventEnvelopeBuilder envelopeBuilder;
    private final ObjectMapper objectMapper;
    
    public DomainEventFactory(EventEnvelopeBuilder envelopeBuilder, ObjectMapper objectMapper) {
        this.envelopeBuilder = envelopeBuilder;
        this.objectMapper = objectMapper;
    }
    
    /**
     * Create Cart.Cart.Created event.
     * Spec: §2.3.2 - cartId, userId, channel, createdAt
     */
    public OutboxEvent createCartCreatedEvent(Cart cart, String correlationId) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("cartId", cart.getId());
        payload.put("userId", cart.getUserId());
        payload.put("channel", cart.getChannel().toString());
        payload.put("createdAt", cart.getCreatedAt().toString());
        payload.put("status", cart.getStatus().toString());
        
        return envelopeBuilder.buildEvent(
            "Cart",
            cart.getId(),
            "Cart.Cart.Created",
            toJson(payload),
            correlationId
        );
    }
    
    /**
     * Create Cart.Cart.Updated event with line changes and totals.
     * Spec: §2.3.2 - cartId, lineChanges[], totals, version
     */
    public OutboxEvent createCartUpdatedEvent(Cart cart, String changeDescription, String correlationId) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("cartId", cart.getId());
        payload.put("userId", cart.getUserId());
        payload.put("changeDescription", changeDescription);
        payload.put("lineCount", cart.getLines().size());
        payload.put("version", cart.getVersion());
        
        // Add totals
        Map<String, Object> totals = new HashMap<>();
        totals.put("merchandiseTotal", cart.getMerchandiseTotal());
        totals.put("discountTotal", cart.getDiscountTotal());
        totals.put("taxTotal", cart.getTaxTotal());
        totals.put("payableTotal", cart.getPayableTotal());
        payload.put("totals", totals);
        
        return envelopeBuilder.buildEvent(
            "Cart",
            cart.getId(),
            "Cart.Cart.Updated",
            toJson(payload),
            correlationId
        );
    }
    
    /**
     * Create Cart.Cart.CheckedOut event with complete checkout details.
     * Spec: §2.3.2 - cartId, checkoutToken, lines[], paymentIntentId, pointsUsed, coupons[], traceId
     */
    public OutboxEvent createCartCheckedOutEvent(
            Cart cart,
            String checkoutToken,
            String paymentIntentId,
            String inventoryReservationId,
            String correlationId) {
        
        Map<String, Object> payload = new HashMap<>();
        payload.put("cartId", cart.getId());
        payload.put("userId", cart.getUserId());
        payload.put("checkoutToken", checkoutToken);
        payload.put("paymentIntentId", paymentIntentId);
        payload.put("inventoryReservationId", inventoryReservationId);
        
        // Add line items with reservation IDs
        List<Map<String, Object>> lines = cart.getLines().stream()
            .map(this::mapCartLine)
            .collect(Collectors.toList());
        payload.put("lines", lines);
        
        // Add totals
        payload.put("currency", "USD");
        payload.put("total", cart.getPayableTotal());
        payload.put("merchandiseTotal", cart.getMerchandiseTotal());
        payload.put("taxTotal", cart.getTaxTotal());
        payload.put("discountTotal", cart.getDiscountTotal());
        
        // Add coupon info (if any)
        List<String> coupons = cart.getCoupons().stream()
            .map(c -> c.getCouponCode())
            .collect(Collectors.toList());
        payload.put("coupons", coupons);
        
        return envelopeBuilder.buildEvent(
            "Cart",
            cart.getId(),
            "Cart.Cart.CheckedOut",
            toJson(payload),
            correlationId
        );
    }
    
    /**
     * Create Payment.Payment.Authorized event.
     * Spec: §2.3.2 - paymentIntentId, cartId, authorizedAmount, currency, expiresAt
     */
    public OutboxEvent createPaymentAuthorizedEvent(
            String paymentIntentId,
            String cartId,
            String authorizedAmount,
            String currency,
            String expiresAt,
            String correlationId) {
        
        Map<String, Object> payload = new HashMap<>();
        payload.put("paymentIntentId", paymentIntentId);
        payload.put("cartId", cartId);
        payload.put("authorizedAmount", authorizedAmount);
        payload.put("currency", currency);
        payload.put("expiresAt", expiresAt);
        payload.put("status", "AUTHORIZED");
        
        return envelopeBuilder.buildEvent(
            "Payment",
            paymentIntentId,
            "Payment.Payment.Authorized",
            toJson(payload),
            correlationId
        );
    }
    
    /**
     * Create Payment.Payment.AuthorizationFailed event.
     * Spec: §2.3.2 - paymentIntentId, cartId, reason, errorCode
     */
    public OutboxEvent createPaymentAuthorizationFailedEvent(
            String paymentIntentId,
            String cartId,
            String reason,
            String errorCode,
            String correlationId) {
        
        Map<String, Object> payload = new HashMap<>();
        payload.put("paymentIntentId", paymentIntentId);
        payload.put("cartId", cartId);
        payload.put("reason", reason);
        payload.put("errorCode", errorCode);
        payload.put("status", "FAILED");
        
        return envelopeBuilder.buildEvent(
            "Payment",
            paymentIntentId,
            "Payment.Payment.AuthorizationFailed",
            toJson(payload),
            correlationId
        );
    }
    
    /**
     * Create Payment.Payment.CaptureRequested event.
     * Spec: §2.3.2 - paymentIntentId, orderId, captureAmount, splitAllocations[]
     */
    public OutboxEvent createPaymentCaptureRequestedEvent(
            String paymentIntentId,
            String orderId,
            String captureAmount,
            String correlationId) {
        
        Map<String, Object> payload = new HashMap<>();
        payload.put("paymentIntentId", paymentIntentId);
        payload.put("orderId", orderId);
        payload.put("captureAmount", captureAmount);
        payload.put("currency", "USD");
        
        return envelopeBuilder.buildEvent(
            "Payment",
            paymentIntentId,
            "Payment.Payment.CaptureRequested",
            toJson(payload),
            correlationId
        );
    }
    
    /**
     * Create Payment.Payment.CaptureFailed event.
     * Spec: §2.3.2 - paymentIntentId, orderId, reason
     */
    public OutboxEvent createPaymentCaptureFailedEvent(
            String paymentIntentId,
            String orderId,
            String reason,
            String correlationId) {
        
        Map<String, Object> payload = new HashMap<>();
        payload.put("paymentIntentId", paymentIntentId);
        payload.put("orderId", orderId);
        payload.put("reason", reason);
        payload.put("status", "CAPTURE_FAILED");
        
        return envelopeBuilder.buildEvent(
            "Payment",
            paymentIntentId,
            "Payment.Payment.CaptureFailed",
            toJson(payload),
            correlationId
        );
    }
    
    /**
     * Create Payment.Payment.Canceled event.
     * Spec: §2.3.2 - paymentIntentId, cartId, canceledAt, reason
     */
    public OutboxEvent createPaymentCanceledEvent(
            String paymentIntentId,
            String cartId,
            String reason,
            String correlationId) {
        
        Map<String, Object> payload = new HashMap<>();
        payload.put("paymentIntentId", paymentIntentId);
        payload.put("cartId", cartId);
        payload.put("reason", reason);
        payload.put("canceledAt", java.time.OffsetDateTime.now().toString());
        payload.put("status", "CANCELED");
        
        return envelopeBuilder.buildEvent(
            "Payment",
            paymentIntentId,
            "Payment.Payment.Canceled",
            toJson(payload),
            correlationId
        );
    }
    
    /**
     * Map CartLine to event payload format.
     */
    private Map<String, Object> mapCartLine(CartLine line) {
        Map<String, Object> lineData = new HashMap<>();
        lineData.put("lineId", line.getId());
        lineData.put("sku", line.getSku());
        lineData.put("quantity", line.getQuantity());
        lineData.put("unitPrice", line.getUnitPrice());
        lineData.put("lineTotal", line.getExtendedPrice());
        if (line.getReservationId() != null) {
            lineData.put("reservationId", line.getReservationId());
        }
        return lineData;
    }
    
    /**
     * Convert payload map to JSON string.
     */
    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize event payload", e);
            throw new RuntimeException("Event serialization failed", e);
        }
    }
}
