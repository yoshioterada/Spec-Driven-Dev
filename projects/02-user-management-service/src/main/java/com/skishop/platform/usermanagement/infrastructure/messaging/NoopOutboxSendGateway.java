package com.skishop.platform.usermanagement.infrastructure.messaging;

import com.skishop.platform.usermanagement.domain.model.OutboxEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class NoopOutboxSendGateway implements OutboxSendGateway {

    private static final Logger LOGGER = LoggerFactory.getLogger(NoopOutboxSendGateway.class);

    @Override
    public void send(OutboxEvent event, String topic) {
        LOGGER.debug("Service Bus publisher disabled; skipping event {} for topic {}", event.getId(), topic);
    }
}
