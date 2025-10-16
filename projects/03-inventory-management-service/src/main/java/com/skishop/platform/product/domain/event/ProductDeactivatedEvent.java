package com.skishop.platform.product.domain.event;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ProductDeactivatedEvent(
        String source,
        UUID productId,
        String sku,
        OffsetDateTime deactivatedAt,
        ProductChangeSet changeSet) {}
