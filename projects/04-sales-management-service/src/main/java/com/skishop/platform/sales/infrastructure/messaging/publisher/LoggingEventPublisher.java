package com.skishop.platform.sales.infrastructure.messaging.publisher;

import com.skishop.platform.sales.domain.model.OutboxEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

/**
 * Stub event publisher that logs events when Azure Service Bus is not configured.
 * Used for local development and testing without Azure infrastructure.
 */
@Component
@ConditionalOnMissingBean(name = "orderTopicSender")
public class LoggingEventPublisher implements EventPublisher {
    
    private static final Logger log = LoggerFactory.getLogger(LoggingEventPublisher.class);
    
    @Override
    public void publish(OutboxEvent event) {
        log.info("Publishing event (stub) - Type: {}, ID: {}, CorrelationId: {}, Payload: {}", 
                 event.getType(), 
                 event.getId(), 
                 event.getCorrelationId(),
                 event.getPayload());
    }
}
