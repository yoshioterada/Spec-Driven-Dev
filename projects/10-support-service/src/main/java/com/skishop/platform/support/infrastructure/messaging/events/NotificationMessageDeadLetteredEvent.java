package com.skishop.platform.support.infrastructure.messaging.events;

import java.time.Instant;

/**
 * Event consumed when a notification message is dead-lettered.
 * Indicates notification delivery failure requiring support intervention.
 */
public record NotificationMessageDeadLetteredEvent(
    String messageId,
    String channel,
    String failureDetail,
    String correlationId,
    String traceId,
    Instant occurredAt
) {
}
