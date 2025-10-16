package com.skishop.platform.product.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.inventory.support.RedisIdempotencyService;
import com.skishop.platform.inventory.support.RedisIdempotencyService.StoredIdempotencyRecord;
import com.skishop.platform.inventory.support.RequireIdempotency;
import com.skishop.platform.product.api.dto.PatchProductRequest;
import com.skishop.platform.product.api.dto.ProductImageRequest;
import com.skishop.platform.product.api.dto.ProductResponse;
import com.skishop.platform.product.api.dto.ProductResponse.BrandResponse;
import com.skishop.platform.product.api.dto.ProductResponse.CategoryResponse;
import com.skishop.platform.product.api.dto.ProductResponse.ImageResponse;
import com.skishop.platform.product.api.dto.ProductResponse.VariantResponse;
import com.skishop.platform.product.api.dto.ProductSearchResponse;
import com.skishop.platform.product.api.dto.ProductSummaryResponse;
import com.skishop.platform.product.api.dto.ProductUpsertRequest;
import com.skishop.platform.product.api.dto.ProductVariantRequest;
import com.skishop.platform.product.api.dto.ReplaceAdditionalSpecsRequest;
import com.skishop.platform.product.api.dto.ReplaceTagsRequest;
import com.skishop.platform.product.application.model.ProductDraft;
import com.skishop.platform.product.application.model.ProductOperationContext;
import com.skishop.platform.product.application.model.ProductPatch;
import com.skishop.platform.product.application.model.ProductSearchCriteria;
import com.skishop.platform.product.application.model.ProductSearchCriteria.ProductSearchCursor;
import com.skishop.platform.product.application.model.ProductSearchCriteria.SortDirection;
import com.skishop.platform.product.application.model.ProductSearchCriteria.SortField;
import com.skishop.platform.product.application.model.ProductSearchResult;
import com.skishop.platform.product.application.model.ProductSummary;
import com.skishop.platform.product.application.port.in.ProductCommandInboundPort;
import com.skishop.platform.product.application.port.in.ProductQueryInboundPort;
import com.skishop.platform.product.domain.model.ProductAggregate;
import com.skishop.platform.product.domain.model.ProductImage;
import com.skishop.platform.product.domain.model.ProductVariant;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Validated
@RequestMapping(path = "/api/v1/products", produces = MediaType.APPLICATION_JSON_VALUE)
@ConditionalOnProperty(
    prefix = "inventory",
    name = {"product.module.enabled", "feature-flags.product-crud-enabled"},
    havingValue = "true")
public class ProductController {

    private static final Base64.Decoder CURSOR_DECODER = Base64.getUrlDecoder();
    private static final String HEADER_CORRELATION_ID = "X-Correlation-Id";
    private static final String HEADER_TRACEPARENT = "traceparent";
    private static final String HEADER_ACTOR_HASH = "X-Actor-Hash";

    private final ProductCommandInboundPort productCommandInboundPort;
    private final ProductQueryInboundPort productQueryInboundPort;
    private final RedisIdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    public ProductController(
            ProductCommandInboundPort productCommandInboundPort,
            ProductQueryInboundPort productQueryInboundPort,
            RedisIdempotencyService idempotencyService,
            ObjectMapper objectMapper) {
        this.productCommandInboundPort = productCommandInboundPort;
        this.productQueryInboundPort = productQueryInboundPort;
        this.idempotencyService = idempotencyService;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    public ResponseEntity<ProductSearchResponse> searchProducts(
            @RequestParam(name = "brandId", required = false) UUID brandId,
            @RequestParam(name = "categoryId", required = false) UUID categoryId,
            @RequestParam(name = "query", required = false) String query,
            @RequestParam(name = "publishStatus", required = false) String publishStatus,
            @RequestParam(name = "active", required = false) Boolean active,
            @RequestParam(name = "priceMin", required = false) BigDecimal priceMin,
            @RequestParam(name = "priceMax", required = false) BigDecimal priceMax,
            @RequestParam(name = "limit", required = false, defaultValue = "20") int limit,
            @RequestParam(name = "cursor", required = false) String cursor,
            @RequestParam(name = "sort", required = false) String sort,
            @RequestParam(name = "direction", required = false) String direction) {

        SortField sortField = parseSortField(sort).orElse(null);
        SortDirection sortDirection = parseSortDirection(direction).orElse(null);

        ProductSearchCriteria criteria = new ProductSearchCriteria(
                Optional.ofNullable(brandId),
                Optional.ofNullable(categoryId),
                Optional.ofNullable(query),
                Optional.ofNullable(publishStatus).map(this::parsePublishStatusValue),
                Optional.ofNullable(active),
                Optional.ofNullable(priceMin),
                Optional.ofNullable(priceMax),
                sortField,
                sortDirection,
                limit,
                decodeCursor(cursor));

        ProductSearchResult result = productQueryInboundPort.search(criteria);
        List<ProductSummaryResponse> summaries = result.items().stream()
                .map(this::toSummaryResponse)
                .toList();
        ProductSearchResponse response = new ProductSearchResponse(summaries, result.nextCursor(), result.hasNext());
        return ResponseEntity.ok(response);
    }

    @GetMapping(path = "/{productId}")
    public ResponseEntity<ProductResponse> getProduct(@PathVariable("productId") UUID productId) {
        ProductAggregate aggregate = productQueryInboundPort
                .findById(productId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
        ProductResponse response = toResponse(aggregate);
        return ResponseEntity.ok().eTag(aggregate.eTag()).body(response);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @RequireIdempotency
    public ResponseEntity<ProductResponse> createProduct(
            @RequestHeader(name = "Idempotency-Key") String idempotencyKey,
            @RequestHeader(name = HEADER_CORRELATION_ID, required = false) String correlationId,
            @RequestHeader(name = HEADER_TRACEPARENT, required = false) String traceparent,
            @RequestHeader(name = HEADER_ACTOR_HASH, required = false) String actorHash,
            @Valid @RequestBody ProductUpsertRequest request) {

        String requestHash = idempotencyService.hashRequest(request);
        Optional<StoredIdempotencyRecord> existing = idempotencyService.find(idempotencyKey);
        if (existing.isPresent()) {
            StoredIdempotencyRecord record = existing.get();
            ProductResponse cached = readCachedProduct(record.payload());
            URI location = buildLocation(cached.id());
            return ResponseEntity.status(record.statusCode())
                    .location(location)
                    .eTag(cached.etag())
                    .body(cached);
        }

        ProductAggregate aggregate = productCommandInboundPort.createProduct(
                toDraft(request),
                operationContext(correlationId, traceparent, actorHash, idempotencyKey, null));

        ProductResponse response = toResponse(aggregate);
        idempotencyService.store(idempotencyKey, requestHash, response, HttpStatus.CREATED.value());
        return ResponseEntity
                .created(buildLocation(aggregate.id()))
                .eTag(aggregate.eTag())
                .body(response);
    }

    @PutMapping(path = "/{productId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @RequireIdempotency
    public ResponseEntity<ProductResponse> replaceProduct(
            @PathVariable("productId") UUID productId,
            @RequestHeader(name = "Idempotency-Key") String idempotencyKey,
            @RequestHeader(name = HEADER_CORRELATION_ID, required = false) String correlationId,
            @RequestHeader(name = HEADER_TRACEPARENT, required = false) String traceparent,
            @RequestHeader(name = HEADER_ACTOR_HASH, required = false) String actorHash,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody ProductUpsertRequest request) {

        ProductAggregate aggregate = productCommandInboundPort.updateProduct(
                productId,
                toDraft(request),
                operationContext(correlationId, traceparent, actorHash, idempotencyKey, parseExpectedVersion(ifMatch)));
        ProductResponse response = toResponse(aggregate);
        return ResponseEntity.ok().eTag(aggregate.eTag()).body(response);
    }

    @PatchMapping(path = "/{productId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @RequireIdempotency
    public ResponseEntity<ProductResponse> patchProduct(
            @PathVariable("productId") UUID productId,
            @RequestHeader(name = "Idempotency-Key") String idempotencyKey,
            @RequestHeader(name = HEADER_CORRELATION_ID, required = false) String correlationId,
            @RequestHeader(name = HEADER_TRACEPARENT, required = false) String traceparent,
            @RequestHeader(name = HEADER_ACTOR_HASH, required = false) String actorHash,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody PatchProductRequest request) {

        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Request body is required");
        }
        ProductAggregate aggregate = productCommandInboundPort.patchProduct(
                productId,
                toPatch(request),
                operationContext(correlationId, traceparent, actorHash, idempotencyKey, parseExpectedVersion(ifMatch)));
        ProductResponse response = toResponse(aggregate);
        return ResponseEntity.ok().eTag(aggregate.eTag()).body(response);
    }

    @DeleteMapping(path = "/{productId}")
    @RequireIdempotency
    public ResponseEntity<Void> deleteProduct(
            @PathVariable("productId") UUID productId,
            @RequestHeader(name = "Idempotency-Key") String idempotencyKey,
            @RequestHeader(name = HEADER_CORRELATION_ID, required = false) String correlationId,
            @RequestHeader(name = HEADER_TRACEPARENT, required = false) String traceparent,
            @RequestHeader(name = HEADER_ACTOR_HASH, required = false) String actorHash,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch) {

        productCommandInboundPort.deleteProduct(
                productId,
                operationContext(correlationId, traceparent, actorHash, idempotencyKey, parseExpectedVersion(ifMatch)));
        return ResponseEntity.noContent().build();
    }

    @PostMapping(path = "/{productId}/variants", consumes = MediaType.APPLICATION_JSON_VALUE)
    @RequireIdempotency
    public ResponseEntity<ProductResponse> addVariant(
            @PathVariable("productId") UUID productId,
            @RequestHeader(name = "Idempotency-Key") String idempotencyKey,
            @RequestHeader(name = HEADER_CORRELATION_ID, required = false) String correlationId,
            @RequestHeader(name = HEADER_TRACEPARENT, required = false) String traceparent,
            @RequestHeader(name = HEADER_ACTOR_HASH, required = false) String actorHash,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody ProductVariantRequest request) {

        ProductAggregate aggregate = productCommandInboundPort.addVariant(
                productId,
                toVariantDraft(request),
                operationContext(correlationId, traceparent, actorHash, idempotencyKey, parseExpectedVersion(ifMatch)));
        ProductResponse response = toResponse(aggregate);
        return ResponseEntity.status(HttpStatus.CREATED).eTag(aggregate.eTag()).body(response);
    }

    @PutMapping(path = "/{productId}/variants/{variantId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @RequireIdempotency
    public ResponseEntity<ProductResponse> updateVariant(
            @PathVariable("productId") UUID productId,
            @PathVariable("variantId") UUID variantId,
            @RequestHeader(name = "Idempotency-Key") String idempotencyKey,
            @RequestHeader(name = HEADER_CORRELATION_ID, required = false) String correlationId,
            @RequestHeader(name = HEADER_TRACEPARENT, required = false) String traceparent,
            @RequestHeader(name = HEADER_ACTOR_HASH, required = false) String actorHash,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody ProductVariantRequest request) {

        ProductAggregate aggregate = productCommandInboundPort.updateVariant(
                productId,
                variantId,
                toVariantDraft(request),
                operationContext(correlationId, traceparent, actorHash, idempotencyKey, parseExpectedVersion(ifMatch)));
        ProductResponse response = toResponse(aggregate);
        return ResponseEntity.ok().eTag(aggregate.eTag()).body(response);
    }

    @DeleteMapping(path = "/{productId}/variants/{variantId}")
    @RequireIdempotency
    public ResponseEntity<ProductResponse> deleteVariant(
            @PathVariable("productId") UUID productId,
            @PathVariable("variantId") UUID variantId,
            @RequestHeader(name = "Idempotency-Key") String idempotencyKey,
            @RequestHeader(name = HEADER_CORRELATION_ID, required = false) String correlationId,
            @RequestHeader(name = HEADER_TRACEPARENT, required = false) String traceparent,
            @RequestHeader(name = HEADER_ACTOR_HASH, required = false) String actorHash,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch) {

        ProductAggregate aggregate = productCommandInboundPort.removeVariant(
                productId,
                variantId,
                operationContext(correlationId, traceparent, actorHash, idempotencyKey, parseExpectedVersion(ifMatch)));
        ProductResponse response = toResponse(aggregate);
        return ResponseEntity.ok().eTag(aggregate.eTag()).body(response);
    }

    @PostMapping(path = "/{productId}/images", consumes = MediaType.APPLICATION_JSON_VALUE)
    @RequireIdempotency
    public ResponseEntity<ProductResponse> addImage(
            @PathVariable("productId") UUID productId,
            @RequestHeader(name = "Idempotency-Key") String idempotencyKey,
            @RequestHeader(name = HEADER_CORRELATION_ID, required = false) String correlationId,
            @RequestHeader(name = HEADER_TRACEPARENT, required = false) String traceparent,
            @RequestHeader(name = HEADER_ACTOR_HASH, required = false) String actorHash,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody ProductImageRequest request) {

        ProductAggregate aggregate = productCommandInboundPort.addImage(
                productId,
                toImageDraft(request),
                operationContext(correlationId, traceparent, actorHash, idempotencyKey, parseExpectedVersion(ifMatch)));
        ProductResponse response = toResponse(aggregate);
        return ResponseEntity.status(HttpStatus.CREATED).eTag(aggregate.eTag()).body(response);
    }

    @PutMapping(path = "/{productId}/images/{imageId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @RequireIdempotency
    public ResponseEntity<ProductResponse> updateImage(
            @PathVariable("productId") UUID productId,
            @PathVariable("imageId") UUID imageId,
            @RequestHeader(name = "Idempotency-Key") String idempotencyKey,
            @RequestHeader(name = HEADER_CORRELATION_ID, required = false) String correlationId,
            @RequestHeader(name = HEADER_TRACEPARENT, required = false) String traceparent,
            @RequestHeader(name = HEADER_ACTOR_HASH, required = false) String actorHash,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody ProductImageRequest request) {

        ProductAggregate aggregate = productCommandInboundPort.updateImage(
                productId,
                imageId,
                toImageDraft(request),
                operationContext(correlationId, traceparent, actorHash, idempotencyKey, parseExpectedVersion(ifMatch)));
        ProductResponse response = toResponse(aggregate);
        return ResponseEntity.ok().eTag(aggregate.eTag()).body(response);
    }

    @DeleteMapping(path = "/{productId}/images/{imageId}")
    @RequireIdempotency
    public ResponseEntity<ProductResponse> deleteImage(
            @PathVariable("productId") UUID productId,
            @PathVariable("imageId") UUID imageId,
            @RequestHeader(name = "Idempotency-Key") String idempotencyKey,
            @RequestHeader(name = HEADER_CORRELATION_ID, required = false) String correlationId,
            @RequestHeader(name = HEADER_TRACEPARENT, required = false) String traceparent,
            @RequestHeader(name = HEADER_ACTOR_HASH, required = false) String actorHash,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch) {

        ProductAggregate aggregate = productCommandInboundPort.removeImage(
                productId,
                imageId,
                operationContext(correlationId, traceparent, actorHash, idempotencyKey, parseExpectedVersion(ifMatch)));
        ProductResponse response = toResponse(aggregate);
        return ResponseEntity.ok().eTag(aggregate.eTag()).body(response);
    }

    @PutMapping(path = "/{productId}/tags", consumes = MediaType.APPLICATION_JSON_VALUE)
    @RequireIdempotency
    public ResponseEntity<ProductResponse> replaceTags(
            @PathVariable("productId") UUID productId,
            @RequestHeader(name = "Idempotency-Key") String idempotencyKey,
            @RequestHeader(name = HEADER_CORRELATION_ID, required = false) String correlationId,
            @RequestHeader(name = HEADER_TRACEPARENT, required = false) String traceparent,
            @RequestHeader(name = HEADER_ACTOR_HASH, required = false) String actorHash,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody ReplaceTagsRequest request) {

        ProductAggregate aggregate = productCommandInboundPort.replaceTags(
                productId,
                request.tags(),
                operationContext(correlationId, traceparent, actorHash, idempotencyKey, parseExpectedVersion(ifMatch)));
        ProductResponse response = toResponse(aggregate);
        return ResponseEntity.ok().eTag(aggregate.eTag()).body(response);
    }

    @PutMapping(path = "/{productId}/specs", consumes = MediaType.APPLICATION_JSON_VALUE)
    @RequireIdempotency
    public ResponseEntity<ProductResponse> replaceAdditionalSpecs(
            @PathVariable("productId") UUID productId,
            @RequestHeader(name = "Idempotency-Key") String idempotencyKey,
            @RequestHeader(name = HEADER_CORRELATION_ID, required = false) String correlationId,
            @RequestHeader(name = HEADER_TRACEPARENT, required = false) String traceparent,
            @RequestHeader(name = HEADER_ACTOR_HASH, required = false) String actorHash,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody ReplaceAdditionalSpecsRequest request) {

        ProductAggregate aggregate = productCommandInboundPort.replaceAdditionalSpecs(
                productId,
                request.specs(),
                operationContext(correlationId, traceparent, actorHash, idempotencyKey, parseExpectedVersion(ifMatch)));
        ProductResponse response = toResponse(aggregate);
        return ResponseEntity.ok().eTag(aggregate.eTag()).body(response);
    }

    private ProductDraft toDraft(ProductUpsertRequest request) {
        return new ProductDraft(
                request.sku(),
                request.name(),
                request.description(),
                request.shortDescription(),
                request.brandId(),
                request.categoryId(),
                request.publishStatus(),
                request.active(),
                request.featured(),
                Boolean.TRUE.equals(request.discontinued()),
                Boolean.TRUE.equals(request.shadowCopy()),
                request.material(),
                request.skiType(),
                request.difficultyLevel(),
                request.length(),
                request.width(),
                request.weight(),
                request.radius(),
                request.flex(),
                request.basePrice(),
                request.salePrice(),
                request.costPrice(),
                request.catalogVersion(),
                request.publishedAt(),
                request.discontinuedAt(),
                toVariantDrafts(request.variants()),
                toImageDrafts(request.images()),
                request.tags() == null ? List.of() : List.copyOf(request.tags()),
                request.additionalSpecs() == null ? Map.of() : Map.copyOf(request.additionalSpecs()));
    }

    private List<ProductDraft.VariantDraft> toVariantDrafts(List<ProductVariantRequest> variants) {
        if (variants == null || variants.isEmpty()) {
            return List.of();
        }
        return variants.stream().map(this::toVariantDraft).toList();
    }

    private ProductDraft.VariantDraft toVariantDraft(ProductVariantRequest request) {
        return new ProductDraft.VariantDraft(
                request.id(),
                request.variantType(),
                request.variantValue(),
                request.sku(),
                request.additionalPrice(),
                Boolean.TRUE.equals(request.defaultVariant()),
                request.stockQuantity());
    }

    private List<ProductDraft.ImageDraft> toImageDrafts(List<ProductImageRequest> images) {
        if (images == null || images.isEmpty()) {
            return List.of();
        }
        return images.stream().map(this::toImageDraft).toList();
    }

    private ProductDraft.ImageDraft toImageDraft(ProductImageRequest request) {
        return new ProductDraft.ImageDraft(
                request.id(),
                request.imageUrl(),
                request.altText(),
                request.imageType(),
                request.sortOrder(),
                Boolean.TRUE.equals(request.primary()),
                request.etag());
    }

    private ProductPatch toPatch(PatchProductRequest request) {
        return new ProductPatch(
                Optional.ofNullable(request.name()),
                Optional.ofNullable(request.description()),
                Optional.ofNullable(request.shortDescription()),
                Optional.ofNullable(request.publishStatus()),
                Optional.ofNullable(request.active()),
                Optional.ofNullable(request.featured()),
                Optional.ofNullable(request.discontinued()),
                Optional.ofNullable(request.material()),
                Optional.ofNullable(request.skiType()),
                Optional.ofNullable(request.difficultyLevel()),
                Optional.ofNullable(request.length()),
                Optional.ofNullable(request.width()),
                Optional.ofNullable(request.weight()),
                Optional.ofNullable(request.radius()),
                Optional.ofNullable(request.flex()),
                Optional.ofNullable(request.basePrice()),
                Optional.ofNullable(request.salePrice()),
                Optional.ofNullable(request.costPrice()));
    }

    private ProductResponse toResponse(ProductAggregate aggregate) {
        List<VariantResponse> variants = aggregate.variants().stream().map(this::toVariantResponse).toList();
        List<ImageResponse> images = aggregate.images().stream().map(this::toImageResponse).toList();
        return new ProductResponse(
                aggregate.id(),
                aggregate.sku(),
                aggregate.name(),
                aggregate.description(),
                aggregate.shortDescription(),
                aggregate.publishStatus(),
                aggregate.active(),
                aggregate.featured(),
                aggregate.discontinued(),
                aggregate.shadowCopy(),
                aggregate.material(),
                aggregate.skiType(),
                aggregate.difficultyLevel(),
                aggregate.length(),
                aggregate.width(),
                aggregate.weight(),
                aggregate.radius(),
                aggregate.flex(),
                aggregate.basePrice(),
                aggregate.salePrice(),
                aggregate.costPrice(),
                aggregate.catalogVersion(),
                aggregate.salesCount(),
                aggregate.viewCount(),
                aggregate.publishedAt(),
                aggregate.discontinuedAt(),
                aggregate.ingestedAt(),
                aggregate.lastSyncedAt(),
                aggregate.createdAt(),
                aggregate.updatedAt(),
                aggregate.version(),
                new BrandResponse(aggregate.brand().id(), aggregate.brand().name(), aggregate.brand().active()),
                new CategoryResponse(
                        aggregate.category().id(),
                        aggregate.category().name(),
                        aggregate.category().path(),
                        aggregate.category().active(),
                        aggregate.category().parentId(),
                        aggregate.category().level()),
                variants,
                images,
                aggregate.tags(),
                aggregate.additionalSpecs(),
                aggregate.eTag());
    }

    private VariantResponse toVariantResponse(ProductVariant variant) {
        return new VariantResponse(
                variant.id(),
                variant.variantType(),
                variant.variantValue(),
                variant.sku(),
                variant.additionalPrice(),
                variant.defaultVariant(),
                variant.stockQuantity(),
                variant.createdAt(),
                variant.updatedAt());
    }

    private ImageResponse toImageResponse(ProductImage image) {
        return new ImageResponse(
                image.id(),
                image.imageUrl(),
                image.altText(),
                image.imageType(),
                image.sortOrder(),
                image.primary(),
                image.etag(),
                image.createdAt(),
                image.updatedAt());
    }

    private ProductSummaryResponse toSummaryResponse(ProductSummary summary) {
        return new ProductSummaryResponse(
                summary.id(),
                summary.sku(),
                summary.name(),
                summary.publishStatus(),
                summary.active(),
                summary.featured(),
                summary.basePrice(),
                summary.salePrice(),
                summary.updatedAt());
    }

    private Optional<ProductSearchCursor> decodeCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return Optional.empty();
        }
        try {
            String decoded = new String(CURSOR_DECODER.decode(cursor), StandardCharsets.UTF_8);
            String[] tokens = decoded.split("\\|", -1);
            if (tokens.length != 2) {
                throw new IllegalArgumentException("Invalid cursor format");
            }
            return Optional.of(new ProductSearchCursor(tokens[0], UUID.fromString(tokens[1])));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid cursor", ex);
        }
    }

    private ProductOperationContext operationContext(
            String correlationId, String traceparent, String actorHash, String idempotencyKey, Optional<Long> expected) {
        return new ProductOperationContext(
                Optional.ofNullable(correlationId),
                Optional.ofNullable(traceparent),
                Optional.ofNullable(actorHash),
                Optional.ofNullable(idempotencyKey),
                expected);
    }

    private Optional<Long> parseExpectedVersion(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            return Optional.empty();
        }
        String token = ifMatch.trim();
        if (token.startsWith("W/")) {
            token = token.substring(2).trim();
        }
        if (token.startsWith("\"") && token.endsWith("\"")) {
            token = token.substring(1, token.length() - 1);
        }
        String[] parts = token.split(":", -1);
        if (parts.length == 0 || parts[0].isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid If-Match header");
        }
        try {
            return Optional.of(Long.parseLong(parts[0]));
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid If-Match version", ex);
        }
    }

    private Optional<SortField> parseSortField(String sort) {
        if (sort == null || sort.isBlank()) {
            return Optional.empty();
        }
        return switch (sort.trim().toUpperCase(Locale.ROOT)) {
            case "NAME" -> Optional.of(SortField.NAME);
            case "PRICE" -> Optional.of(SortField.PRICE);
            case "CREATED_AT", "CREATEDAT", "CREATED" -> Optional.of(SortField.CREATED_AT);
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported sort field");
        };
    }

    private Optional<SortDirection> parseSortDirection(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        return switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "ASC", "ASCENDING" -> Optional.of(SortDirection.ASC);
            case "DESC", "DESCENDING" -> Optional.of(SortDirection.DESC);
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported sort direction");
        };
    }

    private com.skishop.platform.product.domain.model.PublishStatus parsePublishStatusValue(String status) {
        try {
            return com.skishop.platform.product.domain.model.PublishStatus.from(status);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid publish status", ex);
        }
    }

    private ProductResponse readCachedProduct(String payload) {
        try {
            return objectMapper.readValue(payload, ProductResponse.class);
        } catch (JsonProcessingException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to read cached response", ex);
        }
    }

    private URI buildLocation(UUID productId) {
        return URI.create("/api/v1/inventory/products/" + Objects.requireNonNull(productId));
    }
}
