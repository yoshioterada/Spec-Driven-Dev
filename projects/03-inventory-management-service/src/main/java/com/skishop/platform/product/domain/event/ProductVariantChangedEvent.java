package com.skishop.platform.product.domain.event;

import com.skishop.platform.product.domain.model.ProductVariant;
import java.time.OffsetDateTime;
import java.util.UUID;

public record ProductVariantChangedEvent(
        String source,
        ChangeType changeType,
        UUID productId,
        ProductEventPayload product,
        ProductVariant variant,
        OffsetDateTime occurredAt,
        ProductChangeSet changeSet) {

    public enum ChangeType {
        ADDED,
        UPDATED,
        REMOVED
    }
}
