package com.skishop.platform.product.application.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.product.application.model.CatalogProductPayload;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogBrand;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogCategory;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogImage;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogVariant;
import com.skishop.platform.product.application.model.ProductSyncMetadata;
import com.skishop.platform.product.application.model.ProductSyncResult;
import com.skishop.platform.product.application.model.ProductSyncResult.SyncOutcome;
import com.skishop.platform.product.application.port.in.ProductSyncInboundPort;
import com.skishop.platform.product.application.port.out.ProductCachePort;
import com.skishop.platform.product.application.backfill.CatalogSnapshotRequestedEvent;
import com.skishop.platform.product.infrastructure.persistence.entity.BrandEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.CategoryEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductAdditionalSpecEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductAdditionalSpecId;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductImageEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductTagEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductTagId;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductVariantEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.SyncCheckpointEntity;
import com.skishop.platform.product.infrastructure.persistence.repository.BrandJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.CategoryJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductAdditionalSpecJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductImageJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductProjectionAuditRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductTagJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductVariantJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.SyncCheckpointJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductProjectionAuditEntity;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import jakarta.validation.ConstraintViolationException;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.context.ApplicationEventPublisher;

import static com.skishop.platform.product.domain.ProductHashing.hashValue;

public class ProductSyncService implements ProductSyncInboundPort {

    private static final Logger log = LoggerFactory.getLogger(ProductSyncService.class);

    private static final String OBSERVATION_NAME = "inventory.product.sync";
    private static final String METRIC_SYNC_DURATION = "inventory.product.sync.duration";
    private static final String METRIC_SYNC_SUCCESS = "inventory.product.sync.success.count";
    private static final String METRIC_SYNC_FAILURE = "inventory.product.sync.failure.count";
    private static final String METRIC_SYNC_LAG = "inventory.product.projection.lag.seconds";
    private static final String CHECKPOINT_PREFIX = "catalog-event:";

    private final BrandJpaRepository brandRepository;
    private final CategoryJpaRepository categoryRepository;
    private final ProductJpaRepository productRepository;
    private final ProductVariantJpaRepository variantRepository;
    private final ProductImageJpaRepository imageRepository;
    private final ProductTagJpaRepository tagRepository;
    private final ProductAdditionalSpecJpaRepository additionalSpecRepository;
    private final SyncCheckpointJpaRepository checkpointRepository;
    private final ProductProjectionAuditRepository auditRepository;
    private final ProductCachePort cachePort;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;
    private final ObservationRegistry observationRegistry;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;

    public ProductSyncService(
            BrandJpaRepository brandRepository,
            CategoryJpaRepository categoryRepository,
            ProductJpaRepository productRepository,
            ProductVariantJpaRepository variantRepository,
            ProductImageJpaRepository imageRepository,
            ProductTagJpaRepository tagRepository,
            ProductAdditionalSpecJpaRepository additionalSpecRepository,
            SyncCheckpointJpaRepository checkpointRepository,
            ProductProjectionAuditRepository auditRepository,
            ProductCachePort cachePort,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry,
            ObservationRegistry observationRegistry,
            PlatformTransactionManager transactionManager,
            Clock clock,
            ApplicationEventPublisher eventPublisher) {
        this.brandRepository = brandRepository;
        this.categoryRepository = categoryRepository;
        this.productRepository = productRepository;
        this.variantRepository = variantRepository;
        this.imageRepository = imageRepository;
        this.tagRepository = tagRepository;
        this.additionalSpecRepository = additionalSpecRepository;
        this.checkpointRepository = checkpointRepository;
        this.auditRepository = auditRepository;
        this.cachePort = cachePort;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
        this.observationRegistry = observationRegistry;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.eventPublisher = Objects.requireNonNull(eventPublisher);
    }

    @Override
    @Transactional(transactionManager = "productTransactionManager")
    public ProductSyncResult syncProduct(CatalogProductPayload payload, ProductSyncMetadata metadata) {
        Objects.requireNonNull(payload, "payload must not be null");
        Objects.requireNonNull(metadata, "metadata must not be null");
        CatalogBrand brandPayload = Objects.requireNonNull(payload.brand(), "brand must not be null");
        CatalogCategory categoryPayload = Objects.requireNonNull(payload.category(), "category must not be null");

    String skuHash = hashValue(payload.sku());
        Observation observation = Observation.createNotStarted(OBSERVATION_NAME, observationRegistry)
                .lowCardinalityKeyValue("sync.mode", metadata.ingestChannel())
                .lowCardinalityKeyValue("source.system", metadata.sourceSystem())
                .highCardinalityKeyValue("product.sku.hash", skuHash)
                .start();

        Timer.Sample sample = Timer.start(meterRegistry);
        OffsetDateTime now = metadata.receivedAtOrNow(clock);
        try {
            boolean brandChanged = upsertBrand(brandPayload, metadata, now);
            boolean categoryChanged = upsertCategory(categoryPayload, metadata, now);
            ProductSyncResult result = upsertProductHierarchy(payload, metadata, now);

            cachePort.evictBySku(payload.sku());
            updateCheckpoint(metadata, payload.checksum(), now);
            recordSuccessMetrics(metadata, result, sample);
            recordLagMetric(metadata, result, now);

            log.info(
                    "product-sync-success outcome={} skuHash={} productId={} sourceSystem={} channel={} checksum={} brandChanged={} categoryChanged={}",
                    result.outcome(),
                    skuHash,
                    result.productId(),
                    metadata.sourceSystem(),
                    metadata.ingestChannel(),
                    payload.checksum(),
                    brandChanged,
                    categoryChanged);

            observation.highCardinalityKeyValue("product.sync.result", result.outcome().name());
            observation.stop();
            return result;
        } catch (Exception ex) {
            observation.error(ex);
            recordFailureMetrics(metadata, ex, sample);
            persistFailureAudit(payload, metadata, ex);
            log.error(
                    "product-sync-failure skuHash={} productId={} sourceSystem={} channel={} errorCode={} message={}",
                    skuHash,
                    payload.productId(),
                    metadata.sourceSystem(),
                    metadata.ingestChannel(),
                    ex.getClass().getSimpleName(),
                    sanitizeMessage(ex.getMessage()),
                    ex);
            observation.stop();
            throw ex;
        }
    }

    @Override
    public void handleCatalogSnapshot() {
        log.info("Catalog snapshot requested; publishing backfill event");
        eventPublisher.publishEvent(CatalogSnapshotRequestedEvent.manualTrigger());
    }

    private boolean upsertBrand(CatalogBrand brandPayload, ProductSyncMetadata metadata, OffsetDateTime now) {
        boolean created = false;
        BrandEntity entity = brandRepository.findById(brandPayload.id()).orElse(null);
        if (entity == null) {
            entity = new BrandEntity();
            entity.setId(brandPayload.id());
            entity.setCreatedAt(now);
            created = true;
        }
        boolean changed = created || !Objects.equals(entity.getChecksum(), brandPayload.checksum());
        if (changed) {
            entity.setName(brandPayload.name());
            entity.setDescription(brandPayload.description());
            entity.setCountry(brandPayload.country());
            entity.setLogoUrl(brandPayload.logoUrl());
            entity.setWebsiteUrl(brandPayload.websiteUrl());
            entity.setFeatured(brandPayload.featured());
            entity.setActive(brandPayload.active());
            entity.setCatalogVersion(brandPayload.catalogVersion());
            entity.setChecksum(brandPayload.checksum());
            entity.setIngestedAt(coalesce(brandPayload.ingestedAt(), entity.getIngestedAt(), now));
        }
        entity.setLastSyncedAt(coalesce(brandPayload.lastSyncedAt(), now, now));
        entity.setSourceSystem(metadata.sourceSystem());
        entity.setSourceEventId(metadata.eventIdOptional().orElse(null));
        entity.setUpdatedAt(now);
        brandRepository.save(entity);
        return changed;
    }

    private boolean upsertCategory(CatalogCategory categoryPayload, ProductSyncMetadata metadata, OffsetDateTime now) {
        boolean created = false;
        CategoryEntity entity = categoryRepository.findById(categoryPayload.id()).orElse(null);
        if (entity == null) {
            entity = new CategoryEntity();
            entity.setId(categoryPayload.id());
            entity.setCreatedAt(now);
            created = true;
        }
        boolean changed = created || !Objects.equals(entity.getChecksum(), categoryPayload.checksum());
        if (changed) {
            entity.setName(categoryPayload.name());
            entity.setDescription(categoryPayload.description());
            entity.setParentId(categoryPayload.parentId());
            entity.setPath(categoryPayload.path());
            entity.setLevel(categoryPayload.level());
            entity.setSortOrder(categoryPayload.sortOrder());
            entity.setActive(categoryPayload.active());
            entity.setImageUrl(categoryPayload.imageUrl());
            entity.setCatalogVersion(categoryPayload.catalogVersion());
            entity.setChecksum(categoryPayload.checksum());
            entity.setIngestedAt(coalesce(categoryPayload.ingestedAt(), entity.getIngestedAt(), now));
        }
        entity.setLastSyncedAt(coalesce(categoryPayload.lastSyncedAt(), now, now));
        entity.setSourceSystem(metadata.sourceSystem());
        entity.setSourceEventId(metadata.eventIdOptional().orElse(null));
        entity.setUpdatedAt(now);
        categoryRepository.save(entity);
        return changed;
    }

    private ProductSyncResult upsertProductHierarchy(CatalogProductPayload payload, ProductSyncMetadata metadata, OffsetDateTime now) {
        boolean created = false;
        ProductEntity entity = productRepository.findById(payload.productId()).orElse(null);
        if (entity == null) {
            entity = new ProductEntity();
            entity.setId(payload.productId());
            entity.setCreatedAt(now);
            entity.setIngestedAt(coalesce(payload.ingestedAt(), now, now));
            created = true;
        }
        boolean changed = created || !Objects.equals(entity.getChecksum(), payload.checksum());
        if (changed) {
            entity.setSku(payload.sku());
            entity.setName(payload.name());
            entity.setDescription(payload.description());
            entity.setShortDescription(payload.shortDescription());
            entity.setCategoryId(payload.category().id());
            entity.setBrandId(payload.brand().id());
            entity.setMaterial(payload.material());
            entity.setSkiType(payload.skiType());
            entity.setDifficultyLevel(payload.difficultyLevel());
            entity.setLength(payload.length());
            entity.setWidth(payload.width());
            entity.setWeight(payload.weight());
            entity.setRadius(payload.radius());
            entity.setFlex(payload.flex());
            entity.setPublishStatus(payload.publishStatus());
            entity.setActive(payload.active());
            entity.setFeatured(payload.featured());
            entity.setDiscontinued(payload.discontinued());
            entity.setShadowCopy(payload.shadowCopy());
            entity.setBasePrice(payload.basePrice());
            entity.setSalePrice(payload.salePrice());
            entity.setCostPrice(payload.costPrice());
            entity.setSalesCount(Optional.ofNullable(payload.salesCount()).orElse(0L));
            entity.setViewCount(Optional.ofNullable(payload.viewCount()).orElse(0L));
            entity.setCatalogVersion(payload.catalogVersion());
            entity.setPublishedAt(payload.publishedAt());
            entity.setDiscontinuedAt(payload.discontinuedAt());
            entity.setChecksum(payload.checksum());
            entity.setIngestedAt(coalesce(payload.ingestedAt(), entity.getIngestedAt(), now));
        }
        entity.setLastSyncedAt(coalesce(payload.lastSyncedAt(), now, now));
        entity.setSourceSystem(metadata.sourceSystem());
        entity.setSourceEventId(metadata.eventIdOptional().orElse(null));
        entity.setSourceTraceId(metadata.traceIdOptional().orElse(null));
        entity.setUpdatedAt(now);
        productRepository.save(entity);

        if (changed) {
            replaceVariants(payload, metadata, now);
            replaceImages(payload, metadata, now);
            replaceTags(payload, metadata, now);
            replaceAdditionalSpecs(payload, metadata, now);
        }

        SyncOutcome outcome = created
                ? SyncOutcome.CREATED
                : (changed ? SyncOutcome.UPDATED : SyncOutcome.NO_CHANGE);

        return new ProductSyncResult(
                entity.getId(),
                entity.getSku(),
                outcome,
                entity.getIngestedAt(),
                entity.getLastSyncedAt(),
                entity.getChecksum());
    }

    private void replaceVariants(CatalogProductPayload payload, ProductSyncMetadata metadata, OffsetDateTime now) {
        variantRepository.deleteAllByProductId(payload.productId());
        List<CatalogVariant> variants = Optional.ofNullable(payload.variants()).orElse(List.of());
        if (variants.isEmpty()) {
            return;
        }
        List<ProductVariantEntity> entities = variants.stream().map(variant -> {
            ProductVariantEntity entity = new ProductVariantEntity();
            entity.setId(variant.id());
            entity.setProductId(payload.productId());
            entity.setVariantType(variant.variantType());
            entity.setVariantValue(variant.variantValue());
            entity.setSku(variant.sku());
            entity.setAdditionalPrice(variant.additionalPrice());
            entity.setDefaultVariant(variant.defaultVariant());
            entity.setStockQuantity(variant.stockQuantity());
            entity.setSourceSystem(metadata.sourceSystem());
            entity.setSourceEventId(metadata.eventIdOptional().orElse(null));
            entity.setChecksum(variant.checksum());
            entity.setIngestedAt(coalesce(variant.ingestedAt(), now, now));
            entity.setLastSyncedAt(coalesce(variant.lastSyncedAt(), now, now));
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            return entity;
        }).collect(Collectors.toList());
        variantRepository.saveAll(entities);
    }

    private void replaceImages(CatalogProductPayload payload, ProductSyncMetadata metadata, OffsetDateTime now) {
        imageRepository.deleteAllByProductId(payload.productId());
        List<CatalogImage> images = Optional.ofNullable(payload.images()).orElse(List.of());
        if (images.isEmpty()) {
            return;
        }
        List<ProductImageEntity> entities = images.stream().map(image -> {
            ProductImageEntity entity = new ProductImageEntity();
            entity.setId(image.id());
            entity.setProductId(payload.productId());
            entity.setImageUrl(image.imageUrl());
            entity.setAltText(image.altText());
            entity.setImageType(image.imageType());
            entity.setSortOrder(image.sortOrder());
            entity.setPrimary(image.primary());
            entity.setEtag(image.etag());
            entity.setSourceSystem(metadata.sourceSystem());
            entity.setSourceEventId(metadata.eventIdOptional().orElse(null));
            entity.setChecksum(image.checksum());
            entity.setIngestedAt(coalesce(image.ingestedAt(), now, now));
            entity.setLastSyncedAt(coalesce(image.lastSyncedAt(), now, now));
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            return entity;
        }).collect(Collectors.toList());
        imageRepository.saveAll(entities);
    }

    private void replaceTags(CatalogProductPayload payload, ProductSyncMetadata metadata, OffsetDateTime now) {
        tagRepository.deleteAllByProductId(payload.productId());
        List<String> tags = Optional.ofNullable(payload.tags()).orElse(List.of());
        if (tags.isEmpty()) {
            return;
        }
        List<ProductTagEntity> entities = tags.stream()
                .map(String::trim)
                .filter(tag -> !tag.isEmpty())
                .map(tag -> {
                    ProductTagEntity entity = new ProductTagEntity();
                    entity.setId(new ProductTagId(payload.productId(), tag));
                    entity.setSourceSystem(metadata.sourceSystem());
                    entity.setSourceEventId(metadata.eventIdOptional().orElse(null));
                    entity.setChecksum(hashValue(payload.productId() + ":" + tag));
                    entity.setIngestedAt(now);
                    entity.setLastSyncedAt(now);
                    entity.setCreatedAt(now);
                    entity.setUpdatedAt(now);
                    return entity;
                })
                .collect(Collectors.toList());
        if (!entities.isEmpty()) {
            tagRepository.saveAll(entities);
        }
    }

    private void replaceAdditionalSpecs(CatalogProductPayload payload, ProductSyncMetadata metadata, OffsetDateTime now) {
        additionalSpecRepository.deleteAllByProductId(payload.productId());
        Map<String, String> specs = Optional.ofNullable(payload.additionalSpecs()).orElse(Map.of());
        if (specs.isEmpty()) {
            return;
        }
        List<ProductAdditionalSpecEntity> entities = specs.entrySet().stream().map(entry -> {
            ProductAdditionalSpecEntity entity = new ProductAdditionalSpecEntity();
            entity.setId(new ProductAdditionalSpecId(payload.productId(), entry.getKey()));
            entity.setSpecValue(entry.getValue());
            entity.setSourceSystem(metadata.sourceSystem());
            entity.setSourceEventId(metadata.eventIdOptional().orElse(null));
            entity.setChecksum(hashValue(payload.productId() + ":" + entry.getKey() + ":" + entry.getValue()));
            entity.setIngestedAt(now);
            entity.setLastSyncedAt(now);
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            return entity;
        }).collect(Collectors.toList());
        additionalSpecRepository.saveAll(entities);
    }

    private void updateCheckpoint(ProductSyncMetadata metadata, String checksum, OffsetDateTime now) {
        Optional<String> eventId = metadata.eventIdOptional();
        if (eventId.isEmpty()) {
            return;
        }
        String checkpointId = CHECKPOINT_PREFIX + metadata.ingestChannel().toLowerCase(Locale.ROOT);
        SyncCheckpointEntity entity = checkpointRepository.findById(checkpointId).orElseGet(() -> {
            SyncCheckpointEntity created = new SyncCheckpointEntity();
            created.setId(checkpointId);
            return created;
        });
        entity.setLastProcessedEventId(eventId.get());
        entity.setLastPayloadChecksum(checksum);
        entity.setLastProcessedAt(now);
        entity.setUpdatedAt(now);
        checkpointRepository.save(entity);
    }

    private void recordSuccessMetrics(ProductSyncMetadata metadata, ProductSyncResult result, Timer.Sample sample) {
        Timer timer = Timer.builder(METRIC_SYNC_DURATION)
                .tag("channel", metadata.ingestChannel())
                .tag("sourceSystem", metadata.sourceSystem())
                .tag("result", result.outcome().name())
                .register(meterRegistry);
        sample.stop(timer);

        meterRegistry.counter(
                        METRIC_SYNC_SUCCESS,
                        "channel",
                        metadata.ingestChannel(),
                        "sourceSystem",
                        metadata.sourceSystem(),
                        "result",
                        result.outcome().name())
                .increment();
    }

    private void recordLagMetric(ProductSyncMetadata metadata, ProductSyncResult result, OffsetDateTime now) {
        OffsetDateTime lastSyncedAt = result.lastSyncedAt();
        if (lastSyncedAt == null) {
            return;
        }
        long lagSeconds = Math.abs(Duration.between(lastSyncedAt, now).getSeconds());
        meterRegistry.summary(METRIC_SYNC_LAG, "channel", metadata.ingestChannel(), "sourceSystem", metadata.sourceSystem())
                .record(lagSeconds);
    }

    private void recordFailureMetrics(ProductSyncMetadata metadata, Exception ex, Timer.Sample sample) {
        Timer timer = Timer.builder(METRIC_SYNC_DURATION)
                .tag("channel", metadata.ingestChannel())
                .tag("sourceSystem", metadata.sourceSystem())
                .tag("result", "FAILURE")
                .tag("errorCode", ex.getClass().getSimpleName())
                .register(meterRegistry);
        sample.stop(timer);

        meterRegistry.counter(
                        METRIC_SYNC_FAILURE,
                        "channel",
                        metadata.ingestChannel(),
                        "sourceSystem",
                        metadata.sourceSystem(),
                        "errorCode",
                        ex.getClass().getSimpleName())
                .increment();
    }

    private void persistFailureAudit(CatalogProductPayload payload, ProductSyncMetadata metadata, Exception ex) {
        try {
            transactionTemplate.executeWithoutResult(status -> {
                ProductProjectionAuditEntity audit = new ProductProjectionAuditEntity();
                audit.setId(UlidCreator.getUlid().toString());
                audit.setSourceSystem(metadata.sourceSystem());
                audit.setSourceEventId(metadata.eventIdOptional().orElse(null));
                audit.setErrorCode(ex.getClass().getSimpleName());
                audit.setErrorDetail(truncate(sanitizeMessage(ex.getMessage()), 2000));
                audit.setRetryable(isRetryable(ex));
                audit.setOccurredAt(OffsetDateTime.now(clock));
                audit.setPayload(serializePayload(payload));
                auditRepository.save(audit);
            });
        } catch (Exception auditEx) {
            log.warn(
                    "product-sync-audit-failure skuHash={} errorCode={} message={}",
                    hashValue(payload.sku()),
                    auditEx.getClass().getSimpleName(),
                    sanitizeMessage(auditEx.getMessage()));
        }
    }

    private boolean isRetryable(Exception ex) {
        return !(ex instanceof IllegalArgumentException || ex instanceof ConstraintViolationException);
    }

    private String serializePayload(CatalogProductPayload payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            log.debug("Failed to serialise catalog payload for audit", e);
            return null;
        }
    }

    private static String sanitizeMessage(String message) {
        if (message == null) {
            return "";
        }
        String sanitized = message.replace('\n', ' ').replace('\r', ' ');
        return truncate(sanitized, 500);
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private static <T> T coalesce(T primary, T secondary, T fallback) {
        if (primary != null) {
            return primary;
        }
        if (secondary != null) {
            return secondary;
        }
        return fallback;
    }
}
