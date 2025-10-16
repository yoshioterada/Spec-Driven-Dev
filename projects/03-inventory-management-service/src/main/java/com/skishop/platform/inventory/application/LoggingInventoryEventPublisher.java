package com.skishop.platform.inventory.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "inventory.messaging.enabled", havingValue = "false", matchIfMissing = true)
public class LoggingInventoryEventPublisher implements InventoryEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(LoggingInventoryEventPublisher.class);

    @Override
    public void publish(String eventType, String payload, String traceId) {
        log.info("No Service Bus publisher configured; logging eventType={} traceId={} payload={}"
                        + " (event suppressed in non-prod mode)",
                eventType,
                traceId,
                payload);
    }
}
