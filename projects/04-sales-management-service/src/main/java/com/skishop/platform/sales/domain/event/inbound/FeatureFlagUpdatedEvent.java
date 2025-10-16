package com.skishop.platform.sales.domain.event.inbound;

/**
 * Event received when feature flags are updated.
 * Spec §2.3.1 - FeatureFlag.Updated event handling.
 */
public record FeatureFlagUpdatedEvent(
    String flagName,
    boolean enabled,
    String updatedBy,
    String occurredAt,
    String correlationId,
    String traceId
) {}
