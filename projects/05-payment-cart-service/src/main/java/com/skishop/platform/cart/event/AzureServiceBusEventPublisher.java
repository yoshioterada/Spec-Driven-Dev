package com.skishop.platform.cart.event;

import com.azure.messaging.servicebus.ServiceBusMessage;
import com.azure.messaging.servicebus.ServiceBusSenderClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.cart.domain.OutboxEvent;
import io.micrometer.tracing.Tracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Azure Service Bus event publisher with HMAC signing and trace propagation.
 * Publishes Cart.* and Payment.* events to Service Bus topics with security headers.
 * Spec: §1.3, §2.3.2 - Production-ready publisher with signing and resilience
 */
@Component
@ConditionalOnBean(ServiceBusSenderClient.class)
public class AzureServiceBusEventPublisher implements EventPublisher {
    
    private static final Logger log = LoggerFactory.getLogger(AzureServiceBusEventPublisher.class);
    
    private final ServiceBusSenderClient cartTopicSender;
    private final ServiceBusSenderClient paymentTopicSender;
    private final Tracer tracer;
    private final ObjectMapper objectMapper;
    
    @Value("${azure.servicebus.signing.key-id:key-001}")
    private String signingKeyId;
    
    @Value("${azure.servicebus.signing.secret:default-secret-change-me}")
    private String signingSecret;
    
    public AzureServiceBusEventPublisher(
        @Qualifier("cartTopicSender") ServiceBusSenderClient cartTopicSender,
        @Qualifier("paymentTopicSender") ServiceBusSenderClient paymentTopicSender,
        Tracer tracer,
        ObjectMapper objectMapper
    ) {
        this.cartTopicSender = cartTopicSender;
        this.paymentTopicSender = paymentTopicSender;
        this.tracer = tracer;
        this.objectMapper = objectMapper;
    }
    
    @Override
    public void publish(OutboxEvent event) throws EventPublishException {
        try {
            // Determine which topic to use based on event type
            ServiceBusSenderClient sender = selectSender(event.getEventType());
            
            // Create Service Bus message
            ServiceBusMessage message = new ServiceBusMessage(event.getPayload());
            
            // Add standard headers (Spec: §2.3.2 - Event envelope)
            message.getApplicationProperties().put("event-type", event.getEventType());
            message.getApplicationProperties().put("event-id", event.getId());
            message.getApplicationProperties().put("aggregate-type", event.getAggregateType());
            message.getApplicationProperties().put("aggregate-id", event.getAggregateId());
            message.getApplicationProperties().put("occurred-at", event.getOccurredAt().toString());
            message.getApplicationProperties().put("producer", "payment-cart-service");
            
            // Add correlation and trace context (Spec: §1.2 - Observability)
            if (event.getCorrelationId() != null) {
                message.getApplicationProperties().put("correlation-id", event.getCorrelationId());
            }
            
            if (tracer != null && tracer.currentSpan() != null) {
                String traceId = tracer.currentSpan().context().traceId();
                String spanId = tracer.currentSpan().context().spanId();
                message.getApplicationProperties().put("trace-id", traceId);
                message.getApplicationProperties().put("span-id", spanId);
                // W3C traceparent format: version-traceId-spanId-flags
                message.getApplicationProperties().put("traceparent", 
                    String.format("00-%s-%s-01", traceId, spanId));
            } else if (event.getTraceId() != null) {
                message.getApplicationProperties().put("trace-id", event.getTraceId());
            }
            
            // Add HMAC signature for event integrity (Spec: §4 - Event signing)
            String signature = signPayload(event.getPayload());
            message.getApplicationProperties().put("X-Event-Signature", signature);
            message.getApplicationProperties().put("X-Event-Key-Id", signingKeyId);
            
            // Set message ID and partition key for ordering
            message.setMessageId(event.getId());
            message.setPartitionKey(extractPartitionKey(event));
            
            // Send to Service Bus
            sender.sendMessage(message);
            
            log.info("Published event to Service Bus - Type: {}, ID: {}, AggregateId: {}", 
                event.getEventType(), event.getId(), event.getAggregateId());
            
        } catch (Exception e) {
            log.error("Failed to publish event to Service Bus - Type: {}, ID: {}", 
                event.getEventType(), event.getId(), e);
            throw new EventPublishException("Failed to publish event to Service Bus: " + e.getMessage(), e);
        }
    }
    
    /**
     * Select the appropriate sender based on event type.
     * Cart.* events go to cart topic, Payment.* events go to payment topic.
     */
    private ServiceBusSenderClient selectSender(String eventType) {
        if (eventType.startsWith("Payment.")) {
            return paymentTopicSender;
        }
        return cartTopicSender;
    }
    
    /**
     * Sign the event payload using HMAC-SHA256 (Spec: §4 - Event signing).
     */
    private String signPayload(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec secretKeySpec = new SecretKeySpec(
                signingSecret.getBytes(StandardCharsets.UTF_8), 
                "HmacSHA256"
            );
            mac.init(secretKeySpec);
            byte[] hash = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new RuntimeException("Failed to sign event payload", e);
        }
    }
    
    /**
     * Extract partition key from event for ordering.
     * Uses cartId if present in payload for maintaining cart-level sequencing.
     */
    private String extractPartitionKey(OutboxEvent event) {
        // Use aggregate ID as default
        if (event.getAggregateId() != null) {
            return event.getAggregateId();
        }
        
        // Try to extract cartId from JSON payload as fallback
        try {
            JsonNode root = objectMapper.readTree(event.getPayload());
            JsonNode cartIdNode = root.get("cartId");
            if (cartIdNode != null && !cartIdNode.isNull()) {
                return cartIdNode.asText();
            }
        } catch (Exception e) {
            log.debug("Failed to parse JSON payload for partition key extraction: {}", e.getMessage());
        }
        
        // Fallback to correlation ID or event ID
        return event.getCorrelationId() != null ? event.getCorrelationId() : event.getId();
    }
}
