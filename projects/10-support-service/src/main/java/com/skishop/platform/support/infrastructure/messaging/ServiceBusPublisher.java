package com.skishop.platform.support.infrastructure.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Service Bus publisher for sending events to Azure Service Bus topics.
 * Supports event signing per ADR-0008.
 * In production, this would integrate with Azure Service Bus SDK.
 * For local development, this logs events instead.
 */
@Component
public class ServiceBusPublisher {

    private static final Logger log = LoggerFactory.getLogger(ServiceBusPublisher.class);
    private final ObjectMapper objectMapper;

    public ServiceBusPublisher(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Publish an event to Service Bus without signature (legacy).
     * 
     * @param eventType The type of event (e.g., "Support.Case.Opened")
     * @param aggregateId The ID of the aggregate
     * @param payload The event payload
     */
    public void publish(String eventType, String aggregateId, Map<String, Object> payload) {
        publish(eventType, aggregateId, payload, null, null);
    }

    /**
     * Publish an event to Service Bus with optional signature.
     * 
     * @param eventType The type of event (e.g., "Support.Case.Opened")
     * @param aggregateId The ID of the aggregate
     * @param payload The event payload
     * @param signature The HMAC-SHA256 signature (optional)
     * @param keyId The signing key ID (optional)
     */
    public void publish(String eventType, String aggregateId, Map<String, Object> payload, 
                       String signature, String keyId) {
        try {
            // In production, this would use Azure Service Bus SDK to publish
            // For now, we'll log the event for local development
            String payloadJson = objectMapper.writeValueAsString(payload);
            
            log.info("Publishing event to Service Bus: type={}, aggregateId={}, signature={}, keyId={}", 
                eventType, aggregateId, signature != null ? "present" : "none", keyId);
            log.debug("Event payload: {}", payloadJson);
            
            // TODO: Integrate with Azure Service Bus:
            // ServiceBusMessage message = new ServiceBusMessage(payloadJson);
            // message.setContentType("application/json");
            // message.setSubject(eventType);
            // message.getApplicationProperties().put("aggregateId", aggregateId);
            // 
            // if (signature != null && keyId != null) {
            //     message.getApplicationProperties().put("X-Event-Signature", signature);
            //     message.getApplicationProperties().put("X-Event-Key-Id", keyId);
            // }
            // 
            // serviceBusSenderClient.sendMessage(message);
            
        } catch (Exception e) {
            log.error("Failed to publish event {} for aggregate {}", eventType, aggregateId, e);
            throw new RuntimeException("Failed to publish event to Service Bus", e);
        }
    }
}
