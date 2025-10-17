package com.skishop.platform.cart.event.inbound;

import java.time.OffsetDateTime;

/**
 * Inbound event: FeatureFlag.Updated
 * Spec: §2.3.1 - Refreshes feature toggles, alters checkout workflows
 */
public record FeatureFlagUpdatedEvent(
    String flagKey,
    boolean value,
    OffsetDateTime changedAt
) {}
