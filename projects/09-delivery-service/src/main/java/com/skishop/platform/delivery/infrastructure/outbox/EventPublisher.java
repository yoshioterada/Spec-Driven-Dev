package com.skishop.platform.delivery.infrastructure.outbox;

import com.skishop.platform.delivery.domain.entity.OutboxMessage;

/**
 * Interface for publishing events from outbox messages.
 * Implementations can be logging (default), Service Bus, or other messaging systems.
 */
public interface EventPublisher {

    /**
     * Publish an outbox message as an event.
     * 
     * @param message the outbox message to publish
     * @throws Exception if publishing fails
     */
    void publish(OutboxMessage message) throws Exception;
}
