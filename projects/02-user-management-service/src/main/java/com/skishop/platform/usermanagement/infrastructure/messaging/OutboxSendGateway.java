package com.skishop.platform.usermanagement.infrastructure.messaging;

import com.skishop.platform.usermanagement.domain.model.OutboxEvent;

public interface OutboxSendGateway {
    void send(OutboxEvent event, String topic) throws Exception;
}
