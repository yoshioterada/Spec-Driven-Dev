package com.skishop.platform.point.messaging;

import com.azure.messaging.servicebus.ServiceBusClientBuilder;
import com.azure.messaging.servicebus.ServiceBusMessage;
import com.azure.messaging.servicebus.ServiceBusSenderClient;
import com.skishop.platform.point.domain.model.OutboxEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

@Component
public class EventPublisher {

    private static final Logger logger = LoggerFactory.getLogger(EventPublisher.class);
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final String signingKey;
    private final String keyId;
    private final boolean enabled;
    private final String serviceBusConnectionString;
    private final String topicName;
    private ServiceBusSenderClient senderClient;

    public EventPublisher(
            @Value("${loyalty.event.signing-key:default-key}") String signingKey,
            @Value("${loyalty.event.key-id:key-1}") String keyId,
            @Value("${loyalty.event.publisher-enabled:false}") boolean enabled,
            @Value("${azure.servicebus.connection-string:#{null}}") String serviceBusConnectionString,
            @Value("${azure.servicebus.topic-name:loyalty-events-v1}") String topicName) {
        this.signingKey = signingKey;
        this.keyId = keyId;
        this.enabled = enabled;
        this.serviceBusConnectionString = serviceBusConnectionString;
        this.topicName = topicName;
        initializeServiceBusClient();
    }

    private void initializeServiceBusClient() {
        if (enabled && serviceBusConnectionString != null && !serviceBusConnectionString.isEmpty()) {
            try {
                this.senderClient = new ServiceBusClientBuilder()
                        .connectionString(serviceBusConnectionString)
                        .sender()
                        .topicName(topicName)
                        .buildClient();
                logger.info("Azure Service Bus sender initialized for topic: {}", topicName);
            } catch (Exception e) {
                logger.warn("Failed to initialize Azure Service Bus sender. Event publishing will be simulated.", e);
                this.senderClient = null;
            }
        } else {
            logger.info("Azure Service Bus not configured. Event publishing will be simulated.");
            this.senderClient = null;
        }
    }

    public void publish(OutboxEvent event) {
        if (!enabled) {
            logger.debug("Event publisher is disabled, skipping event {}", event.getId());
            return;
        }

        try {
            String signature = generateSignature(event.getPayload());
            
            if (senderClient != null) {
                // Publish to actual Azure Service Bus
                ServiceBusMessage message = new ServiceBusMessage(event.getPayload());
                message.setMessageId(event.getId());
                message.setCorrelationId(event.getCorrelationId());
                message.getApplicationProperties().put("event-type", event.getType());
                message.getApplicationProperties().put("X-Event-Signature", signature);
                message.getApplicationProperties().put("X-Event-Key-Id", keyId);
                message.getApplicationProperties().put("occurred-at", event.getOccurredAt().toString());
                
                senderClient.sendMessage(message);
                logger.info("Published event {} of type {} to Service Bus topic {}", 
                        event.getId(), event.getType(), topicName);
            } else {
                // Simulated publishing when Service Bus is not available
                logger.info("Simulated publish: event {} of type {} with signature (key: {})", 
                        event.getId(), event.getType(), keyId);
                logger.debug("Simulated event published: id={}, type={}", event.getId(), event.getType());
            }
        } catch (Exception e) {
            logger.error("Failed to publish event {}", event.getId(), e);
            throw new RuntimeException("Failed to publish event", e);
        }
    }

    private String generateSignature(String payload) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            SecretKeySpec secretKey = new SecretKeySpec(signingKey.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM);
            mac.init(secretKey);
            byte[] hash = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(hash);
        } catch (Exception e) {
            logger.error("Failed to generate signature", e);
            throw new RuntimeException("Failed to generate signature", e);
        }
    }

    public void close() {
        if (senderClient != null) {
            try {
                senderClient.close();
                logger.info("Azure Service Bus sender closed");
            } catch (Exception e) {
                logger.warn("Error closing Service Bus sender", e);
            }
        }
    }
}
