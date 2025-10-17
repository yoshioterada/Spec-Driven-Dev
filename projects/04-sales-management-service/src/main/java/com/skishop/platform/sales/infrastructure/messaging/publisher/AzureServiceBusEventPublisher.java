package com.skishop.platform.sales.infrastructure.messaging.publisher;

import com.azure.messaging.servicebus.ServiceBusMessage;
import com.azure.messaging.servicebus.ServiceBusSenderClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.sales.domain.model.OutboxEvent;
import io.micrometer.tracing.Tracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 * Publishes events to Service Bus topics with security headers and distributed tracing.
 */
@Component
@ConditionalOnBean(ServiceBusSenderClient.class)
public class AzureServiceBusEventPublisher implements EventPublisher {
    
    private static final Logger log = LoggerFactory.getLogger(AzureServiceBusEventPublisher.class);
    
    private final ServiceBusSenderClient serviceBusSender;
    private final Tracer tracer;
    private final ObjectMapper objectMapper;
    
    @Value("${azure.servicebus.signing.key-id:key-001}")
    private String signingKeyId;
    
    @Value("${azure.servicebus.signing.secret}")
    private String signingSecret;
    
    public AzureServiceBusEventPublisher(
        ServiceBusSenderClient serviceBusSender, 
        Tracer tracer,
        ObjectMapper objectMapper
    ) {
        this.serviceBusSender = serviceBusSender;
        this.tracer = tracer;
        this.objectMapper = objectMapper;
    }
    
    @Override
    public void publish(OutboxEvent event) {
        try {
            // Create Service Bus message
            ServiceBusMessage message = new ServiceBusMessage(event.getPayload());
            
            // Add standard headers
            message.getApplicationProperties().put("event-type", event.getType());
            message.getApplicationProperties().put("event-id", event.getId());
            message.getApplicationProperties().put("correlation-id", event.getCorrelationId());
            message.getApplicationProperties().put("occurred-at", event.getOccurredAt().toString());
            message.getApplicationProperties().put("schema-version", event.getSchemaVersion());
            message.getApplicationProperties().put("producer", event.getProducer());
            
            // Add trace context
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
            
            // Add HMAC signature for event integrity
            String signature = signPayload(event.getPayload());
            message.getApplicationProperties().put("X-Event-Signature", signature);
            message.getApplicationProperties().put("X-Event-Key-Id", signingKeyId);
            
            // Set message ID and partition key for ordering
            message.setMessageId(event.getId());
            message.setPartitionKey(extractPartitionKey(event));
            
            // Send to Service Bus
            serviceBusSender.sendMessage(message);
            
            log.info("Published event to Service Bus - Type: {}, ID: {}, CorrelationId: {}", 
                event.getType(), event.getId(), event.getCorrelationId());
            
        } catch (Exception e) {
            log.error("Failed to publish event to Service Bus - Type: {}, ID: {}", 
                event.getType(), event.getId(), e);
            throw new RuntimeException("Failed to publish event to Service Bus", e);
        }
    }
    
    /**
     * Sign the event payload using HMAC-SHA256.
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
     * Uses orderId if present in payload for maintaining order-level sequencing.
     */
    private String extractPartitionKey(OutboxEvent event) {
        // Use ObjectMapper to reliably extract orderId from JSON payload
        try {
            JsonNode root = objectMapper.readTree(event.getPayload());
            JsonNode orderIdNode = root.get("orderId");
            if (orderIdNode != null && !orderIdNode.isNull()) {
                return orderIdNode.asText();
            }
        } catch (Exception e) {
            log.warn("Failed to parse JSON payload for partition key extraction: {}", e.getMessage());
        }
        // Fallback to correlation ID
        return event.getCorrelationId();
    }
}
