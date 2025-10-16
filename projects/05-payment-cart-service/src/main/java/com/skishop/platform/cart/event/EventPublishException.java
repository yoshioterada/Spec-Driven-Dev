package com.skishop.platform.cart.event;

/**
 * Exception thrown when event publishing fails.
 */
public class EventPublishException extends Exception {
    
    public EventPublishException(String message) {
        super(message);
    }

    public EventPublishException(String message, Throwable cause) {
        super(message, cause);
    }
}
