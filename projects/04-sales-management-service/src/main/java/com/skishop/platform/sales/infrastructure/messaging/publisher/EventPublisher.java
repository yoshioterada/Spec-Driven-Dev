package com.skishop.platform.sales.infrastructure.messaging.publisher;

import com.skishop.platform.sales.domain.model.OutboxEvent;

/**
 * Event publisher interface for Azure Service Bus.
 * Implementations handle event publishing with signing and trace propagation.
 */
public interface EventPublisher {
    
    /**
     * Publish an outbox event to the messaging infrastructure.
     * 
     * @param event The outbox event to publish
     */
    void publish(OutboxEvent event);
}
