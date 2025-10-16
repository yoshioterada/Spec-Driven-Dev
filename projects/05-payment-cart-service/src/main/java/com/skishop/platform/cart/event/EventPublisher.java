package com.skishop.platform.cart.event;

import com.skishop.platform.cart.domain.OutboxEvent;

/**
 * Interface for publishing events to message broker.
 */
public interface EventPublisher {
    
    /**
     * Publish an event to the message broker.
     * 
     * @param event The outbox event to publish
     * @throws EventPublishException if publishing fails
     */
    void publish(OutboxEvent event) throws EventPublishException;
}
