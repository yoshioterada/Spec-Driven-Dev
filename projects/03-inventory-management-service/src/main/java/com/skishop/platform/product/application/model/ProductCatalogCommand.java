package com.skishop.platform.product.application.model;

import com.skishop.platform.product.domain.event.ProductChangeSet;
import com.skishop.platform.product.domain.event.ProductEventPayload;
import com.skishop.platform.product.domain.model.ProductVariant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

public record ProductCatalogCommand(
        UUID productId,
        String sku,
        CommandType commandType,
        String source,
        ProductEventPayload product,
        ProductChangeSet changeSet,
        Optional<ProductVariant> variant,
        OffsetDateTime occurredAt,
        String correlationId,
        String traceId) {

    public ProductCatalogCommand {
        variant = variant == null ? Optional.empty() : variant;
    }

    public enum CommandType {
        CREATE,
        UPDATE,
        DEACTIVATE,
        VARIANT_CHANGED
    }
}
