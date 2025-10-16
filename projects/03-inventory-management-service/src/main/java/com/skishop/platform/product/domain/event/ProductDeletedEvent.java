package com.skishop.platform.product.domain.event;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ProductDeletedEvent(UUID productId, String sku, OffsetDateTime deletedAt) {}
