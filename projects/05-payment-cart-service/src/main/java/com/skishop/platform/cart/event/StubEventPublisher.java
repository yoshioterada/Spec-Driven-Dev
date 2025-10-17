package com.skishop.platform.cart.event;

import com.skishop.platform.cart.domain.OutboxEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Stub implementation of EventPublisher for local development and testing.
 * Only active when Azure Service Bus is not configured.
 * In production, AzureServiceBusEventPublisher is used instead.
 */
@Component
@ConditionalOnProperty(
    value = "azure.servicebus.enabled", 
    havingValue = "false",
    matchIfMissing = true
)
public class StubEventPublisher implements EventPublisher {

    private static final Logger logger = LoggerFactory.getLogger(StubEventPublisher.class);

    @Override
    public void publish(OutboxEvent event) throws EventPublishException {
        // Stub implementation - just log the event
        // In Phase 3+, this will publish to Azure Service Bus
        logger.info("Publishing event (stub): id={}, type={}, aggregateId={}",
                event.getId(), event.getEventType(), event.getAggregateId());

        // Simulate occasional failures for testing retry logic
        if (Math.random() < 0.05) { // 5% failure rate
            throw new EventPublishException("Simulated publish failure");
        }

        logger.debug("Event payload: {}", event.getPayload());
    }
}
