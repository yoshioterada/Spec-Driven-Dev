package com.skishop.platform.point.messaging;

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

    public EventPublisher(
            @Value("${loyalty.event.signing-key:default-key}") String signingKey,
            @Value("${loyalty.event.key-id:key-1}") String keyId,
            @Value("${loyalty.event.publisher-enabled:false}") boolean enabled) {
        this.signingKey = signingKey;
        this.keyId = keyId;
        this.enabled = enabled;
    }

    public void publish(OutboxEvent event) {
        if (!enabled) {
            logger.debug("Event publisher is disabled, skipping event {}", event.getId());
            return;
        }

        // TODO: When Azure Service Bus is configured, publish to actual topic
        // For now, just log that the event would be published
        try {
            String signature = generateSignature(event.getPayload());
            logger.info("Would publish event {} of type {} with signature (key: {})", 
                    event.getId(), event.getType(), keyId);
            // In Phase 2, this is a mock implementation
            // Phase 3 will add actual Service Bus integration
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
}
