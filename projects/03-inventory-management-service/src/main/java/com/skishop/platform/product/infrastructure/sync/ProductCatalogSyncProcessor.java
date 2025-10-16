package com.skishop.platform.product.infrastructure.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.skishop.platform.product.application.model.CatalogProductPayload;
import com.skishop.platform.product.application.model.ProductSyncMetadata;
import com.skishop.platform.product.application.model.ProductSyncResult;
import com.skishop.platform.product.application.port.in.ProductSyncInboundPort;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@ConditionalOnBean(ProductSyncInboundPort.class)
public class ProductCatalogSyncProcessor {

    private static final Logger log = LoggerFactory.getLogger(ProductCatalogSyncProcessor.class);

    private final ProductSyncInboundPort productSyncInboundPort;
    private final CatalogProductRestClient catalogProductRestClient;
    public ProductCatalogSyncProcessor(
            ProductSyncInboundPort productSyncInboundPort,
            CatalogProductRestClient catalogProductRestClient) {
        this.productSyncInboundPort = productSyncInboundPort;
        this.catalogProductRestClient = catalogProductRestClient;
    }

    public void process(JsonNode rootNode) {
        UUID productId = extractProductId(rootNode);
        if (productId == null) {
            log.warn("Received catalog event without a valid product identifier");
            return;
        }

        Optional<CatalogProductPayload> payloadOptional = catalogProductRestClient.fetchProduct(productId);
        if (payloadOptional.isEmpty()) {
            log.warn("Catalog product payload unavailable for productId={} - skipping sync", productId);
            return;
        }

    ProductSyncMetadata metadata = buildMetadata(rootNode);
    ProductSyncResult result = productSyncInboundPort.syncProduct(payloadOptional.get(), metadata);
        log.debug(
                "Product sync completed for productId={} outcome={}", result.productId(), result.outcome());
    }

    private UUID extractProductId(JsonNode rootNode) {
        String rawProductId = null;
        JsonNode dataNode = rootNode.path("data");
        if (!dataNode.isMissingNode()) {
            rawProductId = dataNode.path("product_id").asText(null);
        }
        if (!StringUtils.hasText(rawProductId)) {
            return null;
        }
        try {
            return UUID.fromString(rawProductId);
        } catch (IllegalArgumentException ex) {
            log.error("Catalog event contained invalid product_id={}", rawProductId, ex);
            return null;
        }
    }

    private ProductSyncMetadata buildMetadata(JsonNode rootNode) {
        String sourceSystem = valueOrDefault(rootNode, "producer", "catalog-service");
        String eventId = valueOrNull(rootNode, "id");
        String traceId = valueOrNull(rootNode, "trace_id");
        String correlationId = valueOrNull(rootNode, "correlation_id");
    OffsetDateTime occurredAt = parseOffsetDateTime(rootNode.path("occurred_at").asText(null));
    return new ProductSyncMetadata(sourceSystem, "EVENT", eventId, traceId, correlationId, occurredAt);
    }

    private String valueOrDefault(JsonNode node, String fieldName, String defaultValue) {
        String value = node.path(fieldName).asText(null);
        return StringUtils.hasText(value) ? value : defaultValue;
    }

    private String valueOrNull(JsonNode node, String fieldName) {
        String value = node.path(fieldName).asText(null);
        return StringUtils.hasText(value) ? value : null;
    }

    private OffsetDateTime parseOffsetDateTime(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(raw);
        } catch (DateTimeParseException ex) {
            log.warn("Unable to parse occurred_at={} from catalog event", raw, ex);
            return null;
        }
    }
}
