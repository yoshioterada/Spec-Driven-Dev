package com.skishop.platform.delivery.infrastructure.outbox;

import com.skishop.platform.delivery.domain.entity.OutboxMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Logging-based event publisher for local development and testing.
 * Logs events instead of publishing to actual message broker.
 */
@Component
@Slf4j
@ConditionalOnProperty(name = "delivery.messaging.enabled", havingValue = "false", matchIfMissing = true)
public class LoggingEventPublisher implements EventPublisher {

    @Override
    public void publish(OutboxMessage message) {
        log.info("EVENT PUBLISHED [Local Mode]: type={}, id={}, occurredAt={}, payload={}", 
            message.getEventType(),
            message.getId(),
            message.getOccurredAt(),
            truncatePayload(message.getPayload()));
    }

    private String truncatePayload(String payload) {
        if (payload == null) {
            return "null";
        }
        return payload.length() > 200 ? payload.substring(0, 200) + "..." : payload;
    }
}
