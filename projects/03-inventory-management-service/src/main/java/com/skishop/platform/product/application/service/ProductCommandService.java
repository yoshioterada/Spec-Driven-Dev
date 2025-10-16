package com.skishop.platform.product.application.service;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.inventory.application.OutboxService;
import com.skishop.platform.product.application.model.ProductCatalogCommand;
import com.skishop.platform.product.application.model.ProductDraft;
import com.skishop.platform.product.application.model.ProductOperationContext;
import com.skishop.platform.product.application.model.ProductPatch;
import com.skishop.platform.product.application.port.in.ProductCommandInboundPort;
import com.skishop.platform.product.application.port.out.CatalogCommandGateway;
import com.skishop.platform.product.application.port.out.ProductCachePort;
import com.skishop.platform.product.domain.event.ProductCreatedEvent;
import com.skishop.platform.product.domain.event.ProductEventPayload;
import com.skishop.platform.product.domain.event.ProductChangeSet;
import com.skishop.platform.product.domain.event.ProductDeactivatedEvent;
import com.skishop.platform.product.domain.event.ProductUpdatedEvent;
import com.skishop.platform.product.domain.event.ProductVariantChangedEvent;
import com.skishop.platform.product.domain.event.ProductVariantChangedEvent.ChangeType;
import com.skishop.platform.product.domain.exception.ProductConflictException;
import com.skishop.platform.product.domain.exception.ProductNotFoundException;
import com.skishop.platform.product.domain.exception.ProductValidationException;
import com.skishop.platform.product.domain.model.ProductAggregate;
import com.skishop.platform.product.domain.model.ProductVariant;
import com.skishop.platform.product.domain.model.PublishStatus;
import com.skishop.platform.product.domain.validation.ProductValidator;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductAdditionalSpecEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductAdditionalSpecId;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductImageEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductTagEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductTagId;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductVariantEntity;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductAdditionalSpecJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductImageJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductTagJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductVariantJpaRepository;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Transactional(transactionManager = "productTransactionManager")
public class ProductCommandService implements ProductCommandInboundPort {

    private static final Logger log = LoggerFactory.getLogger(ProductCommandService.class);

    private static final String AGGREGATE_TYPE = "Product";
    private static final String EVENT_PRODUCT_CREATED = "Inventory.Product.Created";
    private static final String EVENT_PRODUCT_UPDATED = "Inventory.Product.Updated";
    private static final String EVENT_PRODUCT_DEACTIVATED = "Inventory.Product.Deactivated";
    private static final String EVENT_PRODUCT_VARIANT_CHANGED = "Inventory.Product.VariantChanged";
    private static final String SOURCE_SYSTEM = "INVENTORY";

    private final ProductValidator validator;
    private final ProductJpaRepository productRepository;
    private final ProductVariantJpaRepository variantRepository;
    private final ProductImageJpaRepository imageRepository;
    private final ProductTagJpaRepository tagRepository;
    private final ProductAdditionalSpecJpaRepository specRepository;
    private final OutboxService outboxService;
    private final ProductAggregateMapper aggregateMapper;
    private final ProductCachePort cachePort;
    private final CatalogCommandGateway catalogCommandGateway;
    private final ProductChangeSetCalculator changeSetCalculator;

    public ProductCommandService(
            ProductValidator validator,
            ProductJpaRepository productRepository,
            ProductVariantJpaRepository variantRepository,
            ProductImageJpaRepository imageRepository,
            ProductTagJpaRepository tagRepository,
            ProductAdditionalSpecJpaRepository specRepository,
            OutboxService outboxService,
            ProductAggregateMapper aggregateMapper,
            ProductCachePort cachePort,
            CatalogCommandGateway catalogCommandGateway) {
        this.validator = validator;
        this.productRepository = productRepository;
        this.variantRepository = variantRepository;
        this.imageRepository = imageRepository;
        this.tagRepository = tagRepository;
        this.specRepository = specRepository;
        this.outboxService = outboxService;
        this.aggregateMapper = aggregateMapper;
        this.cachePort = cachePort;
        this.catalogCommandGateway = catalogCommandGateway;
        this.changeSetCalculator = new ProductChangeSetCalculator();
    }

    @Override
    public ProductAggregate createProduct(ProductDraft draft, ProductOperationContext context) {
        Objects.requireNonNull(draft, "draft");
        validator.validateForCreate(draft);
        UUID productId = UlidCreator.getUlid().toUuid();
        OffsetDateTime now = nowUtc();

        ProductEntity entity = new ProductEntity();
        entity.setId(productId);
        entity.setCreatedAt(now);
        entity.setIngestedAt(now);
        applyDraft(entity, draft, now);
        productRepository.save(entity);

        replaceVariants(productId, draft.variants(), now);
        replaceImages(productId, draft.images(), now);
        replaceTags(productId, draft.tags(), now);
        replaceSpecs(productId, draft.additionalSpecs(), now);

        ProductAggregate aggregate = aggregateMapper.requireById(productId);
        ProductChangeSet changeSet = changeSetCalculator.created(aggregate);
        ProductEventPayload payload = toEventPayload(aggregate);
        emitProductCreated(aggregate, payload, changeSet, context);
        cachePort.evictBySku(entity.getSku());
        cachePort.evictSearchResults();
        return aggregate;
    }

    @Override
    public ProductAggregate updateProduct(UUID productId, ProductDraft draft, ProductOperationContext context) {
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(draft, "draft");
        ProductEntity existing = productRepository
                .findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
        verifyExpectedVersion(existing, context);
        ProductAggregate beforeAggregate = aggregateMapper.requireById(productId);
        validator.validateForUpdate(productId, draft);

        PublishStatus previousStatus = PublishStatus.from(existing.getPublishStatus());
        ensureTransitionAllowed(previousStatus, draft.publishStatus());

        String previousSku = existing.getSku();
        OffsetDateTime now = nowUtc();
        applyDraft(existing, draft, now);
        productRepository.save(existing);

        replaceVariants(productId, draft.variants(), now);
        replaceImages(productId, draft.images(), now);
        replaceTags(productId, draft.tags(), now);
        replaceSpecs(productId, draft.additionalSpecs(), now);

        ProductAggregate aggregate = aggregateMapper.requireById(productId);
        ProductChangeSet changeSet = changeSetCalculator.updated(beforeAggregate, aggregate);
        ProductEventPayload payload = toEventPayload(aggregate);
        emitProductUpdated(aggregate, payload, changeSet, context);
        evictSku(previousSku, aggregate.sku());
        cachePort.evictSearchResults();
        return aggregate;
    }

    @Override
    public ProductAggregate patchProduct(UUID productId, ProductPatch patch, ProductOperationContext context) {
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(patch, "patch");
        ProductEntity existing = productRepository
                .findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
        verifyExpectedVersion(existing, context);
        ProductAggregate beforeAggregate = aggregateMapper.requireById(productId);
        validator.validatePatch(productId, patch, existing);

        String previousSku = existing.getSku();
        PublishStatus previousStatus = PublishStatus.from(existing.getPublishStatus());
        patch.publishStatus().ifPresent(status -> ensureTransitionAllowed(previousStatus, status));

        OffsetDateTime now = nowUtc();
        applyPatch(existing, patch, now, previousStatus);
        productRepository.save(existing);

        ProductAggregate aggregate = aggregateMapper.requireById(productId);
        ProductChangeSet changeSet = changeSetCalculator.updated(beforeAggregate, aggregate);
        ProductEventPayload payload = toEventPayload(aggregate);
        emitProductUpdated(aggregate, payload, changeSet, context);
        evictSku(previousSku, aggregate.sku());
        cachePort.evictSearchResults();
        return aggregate;
    }

    @Override
    public void deleteProduct(UUID productId, ProductOperationContext context) {
        Objects.requireNonNull(productId, "productId");
        ProductEntity existing = productRepository
                .findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
        verifyExpectedVersion(existing, context);
        ProductAggregate beforeAggregate = aggregateMapper.requireById(productId);

        PublishStatus currentStatus = PublishStatus.from(existing.getPublishStatus());
        if (currentStatus == PublishStatus.DISCONTINUED && !existing.isActive()) {
            log.debug("Product {} already discontinued; delete operation is idempotent", productId);
            return;
        }

        OffsetDateTime now = nowUtc();
        existing.setActive(false);
        existing.setDiscontinued(true);
        existing.setDiscontinuedAt(now);
        existing.setPublishStatus(PublishStatus.DISCONTINUED.name());
        existing.setUpdatedAt(now);
        existing.setLastSyncedAt(now);
        productRepository.save(existing);

        ProductAggregate aggregate = aggregateMapper.requireById(productId);
        ProductChangeSet changeSet = changeSetCalculator.updated(beforeAggregate, aggregate);
    ProductEventPayload payload = toEventPayload(aggregate);
    emitProductDeactivated(aggregate, payload, changeSet, context);
        cachePort.evictBySku(existing.getSku());
        cachePort.evictSearchResults();
    }

    @Override
    public ProductAggregate addVariant(UUID productId, ProductDraft.VariantDraft variant, ProductOperationContext context) {
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(variant, "variant");
        ProductEntity product = productRepository
                .findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
    verifyExpectedVersion(product, context);
    ProductAggregate beforeAggregate = aggregateMapper.requireById(productId);

        validateVariantDraft(productId, variant, null);
        OffsetDateTime now = nowUtc();
        ProductVariantEntity entity = toVariantEntity(productId, variant, now);
        variantRepository.save(entity);

        touchProduct(product, now);
        ProductAggregate aggregate = aggregateMapper.requireById(productId);
    ProductVariant variantModel = aggregate.variants().stream()
        .filter(v -> v.id().equals(entity.getId()))
        .findFirst()
        .orElseThrow(() -> new ProductNotFoundException("Variant not found after creation: %s".formatted(entity.getId())));
    ProductChangeSet changeSet = changeSetCalculator.updated(beforeAggregate, aggregate);
    ProductEventPayload payload = toEventPayload(aggregate);
    emitVariantChanged(aggregate, payload, variantModel, ChangeType.ADDED, changeSet, context);
    cachePort.evictBySku(product.getSku());
    cachePort.evictSearchResults();
        return aggregate;
    }

    @Override
    public ProductAggregate updateVariant(UUID productId, UUID variantId, ProductDraft.VariantDraft variant, ProductOperationContext context) {
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(variantId, "variantId");
        Objects.requireNonNull(variant, "variant");
        ProductEntity product = productRepository
                .findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
    verifyExpectedVersion(product, context);
    ProductAggregate beforeAggregate = aggregateMapper.requireById(productId);

        ProductVariantEntity entity = variantRepository
                .findById(variantId)
                .orElseThrow(() -> new ProductNotFoundException("Variant not found: %s".formatted(variantId)));
        if (!entity.getProductId().equals(productId)) {
            throw new ProductNotFoundException("Variant does not belong to product %s".formatted(productId));
        }

        validateVariantDraft(productId, variant, variantId);
        OffsetDateTime now = nowUtc();
        applyVariant(entity, variant, now);
        variantRepository.save(entity);

        touchProduct(product, now);
        ProductAggregate aggregate = aggregateMapper.requireById(productId);
    ProductVariant variantModel = aggregate.variants().stream()
        .filter(v -> v.id().equals(entity.getId()))
        .findFirst()
        .orElseThrow(() -> new ProductNotFoundException("Variant not found after update: %s".formatted(entity.getId())));
    ProductChangeSet changeSet = changeSetCalculator.updated(beforeAggregate, aggregate);
    ProductEventPayload payload = toEventPayload(aggregate);
    emitVariantChanged(aggregate, payload, variantModel, ChangeType.UPDATED, changeSet, context);
    cachePort.evictBySku(product.getSku());
    cachePort.evictSearchResults();
        return aggregate;
    }

    @Override
    public ProductAggregate removeVariant(UUID productId, UUID variantId, ProductOperationContext context) {
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(variantId, "variantId");
        ProductEntity product = productRepository
                .findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
    verifyExpectedVersion(product, context);
    ProductAggregate beforeAggregate = aggregateMapper.requireById(productId);

        ProductVariantEntity entity = variantRepository
                .findById(variantId)
                .orElseThrow(() -> new ProductNotFoundException("Variant not found: %s".formatted(variantId)));
        if (!entity.getProductId().equals(productId)) {
            throw new ProductNotFoundException("Variant does not belong to product %s".formatted(productId));
        }
    ProductVariant removedVariant = toDomainVariant(entity);
        variantRepository.delete(entity);

        OffsetDateTime now = nowUtc();
        touchProduct(product, now);
        ProductAggregate aggregate = aggregateMapper.requireById(productId);
    ProductChangeSet changeSet = changeSetCalculator.updated(beforeAggregate, aggregate);
    ProductEventPayload payload = toEventPayload(aggregate);
    emitVariantChanged(aggregate, payload, removedVariant, ChangeType.REMOVED, changeSet, context);
    cachePort.evictBySku(product.getSku());
    cachePort.evictSearchResults();
        return aggregate;
    }

    @Override
    public ProductAggregate addImage(UUID productId, ProductDraft.ImageDraft image, ProductOperationContext context) {
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(image, "image");
        ProductEntity product = productRepository
                .findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
    verifyExpectedVersion(product, context);
    ProductAggregate beforeAggregate = aggregateMapper.requireById(productId);

        validateImageDraft(productId, image, null);
        OffsetDateTime now = nowUtc();
        if (image.primary()) {
            demotePrimaryImages(productId, now);
        } else {
            ensurePrimaryExists(productId);
        }

        ProductImageEntity entity = toImageEntity(productId, image, now);
        imageRepository.save(entity);

        touchProduct(product, now);
        ProductAggregate aggregate = aggregateMapper.requireById(productId);
        ProductChangeSet changeSet = changeSetCalculator.updated(beforeAggregate, aggregate);
        ProductEventPayload payload = toEventPayload(aggregate);
        emitProductUpdated(aggregate, payload, changeSet, context);
        cachePort.evictBySku(product.getSku());
        cachePort.evictSearchResults();
        return aggregate;
    }

    @Override
    public ProductAggregate updateImage(UUID productId, UUID imageId, ProductDraft.ImageDraft image, ProductOperationContext context) {
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(imageId, "imageId");
        Objects.requireNonNull(image, "image");
        ProductEntity product = productRepository
                .findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
    verifyExpectedVersion(product, context);
    ProductAggregate beforeAggregate = aggregateMapper.requireById(productId);

        ProductImageEntity entity = imageRepository
                .findById(imageId)
                .orElseThrow(() -> new ProductNotFoundException("Image not found: %s".formatted(imageId)));
        if (!entity.getProductId().equals(productId)) {
            throw new ProductNotFoundException("Image does not belong to product %s".formatted(productId));
        }

        validateImageDraft(productId, image, imageId);
        OffsetDateTime now = nowUtc();
        if (image.primary()) {
            demotePrimaryImages(productId, now);
        }
        applyImage(entity, image, now);
        imageRepository.save(entity);
        ensurePrimaryAfterRemoval(productId, now);

        touchProduct(product, now);
        ProductAggregate aggregate = aggregateMapper.requireById(productId);
        ProductChangeSet changeSet = changeSetCalculator.updated(beforeAggregate, aggregate);
        ProductEventPayload payload = toEventPayload(aggregate);
        emitProductUpdated(aggregate, payload, changeSet, context);
        cachePort.evictBySku(product.getSku());
        cachePort.evictSearchResults();
        return aggregate;
    }

    @Override
    public ProductAggregate removeImage(UUID productId, UUID imageId, ProductOperationContext context) {
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(imageId, "imageId");
        ProductEntity product = productRepository
                .findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
        verifyExpectedVersion(product, context);
        ProductAggregate beforeAggregate = aggregateMapper.requireById(productId);

        ProductImageEntity entity = imageRepository
                .findById(imageId)
                .orElseThrow(() -> new ProductNotFoundException("Image not found: %s".formatted(imageId)));
        if (!entity.getProductId().equals(productId)) {
            throw new ProductNotFoundException("Image does not belong to product %s".formatted(productId));
        }
        OffsetDateTime now = nowUtc();
        imageRepository.delete(entity);
        ensurePrimaryAfterRemoval(productId, now);
        touchProduct(product, now);
        ProductAggregate aggregate = aggregateMapper.requireById(productId);
        ProductChangeSet changeSet = changeSetCalculator.updated(beforeAggregate, aggregate);
        ProductEventPayload payload = toEventPayload(aggregate);
        emitProductUpdated(aggregate, payload, changeSet, context);
        cachePort.evictBySku(product.getSku());
        cachePort.evictSearchResults();
        return aggregate;
    }

    @Override
    public ProductAggregate replaceTags(UUID productId, List<String> tags, ProductOperationContext context) {
        Objects.requireNonNull(productId, "productId");
        ProductEntity product = productRepository
                .findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
    verifyExpectedVersion(product, context);
    ProductAggregate beforeAggregate = aggregateMapper.requireById(productId);

        OffsetDateTime now = nowUtc();
        tagRepository.deleteAllByProductId(productId);
        if (tags != null && !tags.isEmpty()) {
            List<ProductTagEntity> entities = tags.stream()
                    .filter(StringUtils::hasText)
                    .map(tag -> buildTagEntity(productId, tag.trim(), now))
                    .distinct()
                    .toList();
            tagRepository.saveAll(entities);
        }

        touchProduct(product, now);
        ProductAggregate aggregate = aggregateMapper.requireById(productId);
        ProductChangeSet changeSet = changeSetCalculator.updated(beforeAggregate, aggregate);
        ProductEventPayload payload = toEventPayload(aggregate);
        emitProductUpdated(aggregate, payload, changeSet, context);
        cachePort.evictBySku(product.getSku());
        cachePort.evictSearchResults();
        return aggregate;
    }

    @Override
    public ProductAggregate replaceAdditionalSpecs(UUID productId, Map<String, String> specs, ProductOperationContext context) {
        Objects.requireNonNull(productId, "productId");
        ProductEntity product = productRepository
                .findById(productId)
                .orElseThrow(() -> new ProductNotFoundException(productId));
    verifyExpectedVersion(product, context);
    ProductAggregate beforeAggregate = aggregateMapper.requireById(productId);

        OffsetDateTime now = nowUtc();
        specRepository.deleteAllByProductId(productId);
        if (specs != null && !specs.isEmpty()) {
            List<ProductAdditionalSpecEntity> entities = specs.entrySet().stream()
                    .filter(entry -> StringUtils.hasText(entry.getKey()))
                    .map(entry -> buildSpecEntity(productId, entry.getKey().trim(), entry.getValue(), now))
                    .toList();
            specRepository.saveAll(entities);
        }

        touchProduct(product, now);
        ProductAggregate aggregate = aggregateMapper.requireById(productId);
        ProductChangeSet changeSet = changeSetCalculator.updated(beforeAggregate, aggregate);
        ProductEventPayload payload = toEventPayload(aggregate);
        emitProductUpdated(aggregate, payload, changeSet, context);
        cachePort.evictBySku(product.getSku());
        cachePort.evictSearchResults();
        return aggregate;
    }

    private void applyDraft(ProductEntity entity, ProductDraft draft, OffsetDateTime now) {
        entity.setSku(trim(draft.sku()));
        entity.setName(trim(draft.name()));
        entity.setDescription(trim(draft.description()));
        entity.setShortDescription(trim(draft.shortDescription()));
        entity.setBrandId(draft.brandId());
        entity.setCategoryId(draft.categoryId());
        entity.setPublishStatus(draft.publishStatus().name());
        entity.setActive(draft.active());
        entity.setFeatured(draft.featured());
        entity.setDiscontinued(draft.discontinued() || draft.publishStatus() == PublishStatus.DISCONTINUED);
        entity.setShadowCopy(draft.shadowCopy());
        entity.setMaterial(trim(draft.material()));
        entity.setSkiType(trim(draft.skiType()));
        entity.setDifficultyLevel(trim(draft.difficultyLevel()));
        entity.setLength(trim(draft.length()));
        entity.setWidth(trim(draft.width()));
        entity.setWeight(trim(draft.weight()));
        entity.setRadius(trim(draft.radius()));
        entity.setFlex(trim(draft.flex()));
        entity.setBasePrice(draft.basePrice());
        entity.setSalePrice(draft.salePrice());
        entity.setCostPrice(draft.costPrice());
        entity.setCatalogVersion(draft.catalogVersion());
        entity.setSalesCount(Optional.ofNullable(entity.getSalesCount()).orElse(0L));
        entity.setViewCount(Optional.ofNullable(entity.getViewCount()).orElse(0L));
        entity.setUpdatedAt(now);
        entity.setLastSyncedAt(now);
        entity.setSourceSystem(SOURCE_SYSTEM);

        OffsetDateTime publishedAt = draft.publishedAt();
        if (draft.publishStatus() == PublishStatus.PUBLISHED && publishedAt == null) {
            publishedAt = now;
        }
        entity.setPublishedAt(publishedAt);

        OffsetDateTime discontinuedAt = draft.discontinuedAt();
        if ((draft.discontinued() || draft.publishStatus() == PublishStatus.DISCONTINUED) && discontinuedAt == null) {
            discontinuedAt = now;
        }
        if (!entity.isDiscontinued() && draft.publishStatus() != PublishStatus.DISCONTINUED && draft.discontinuedAt() == null) {
            discontinuedAt = null;
        }
        entity.setDiscontinuedAt(discontinuedAt);
    }

    private void applyPatch(ProductEntity entity, ProductPatch patch, OffsetDateTime now, PublishStatus previousStatus) {
        patch.name().map(this::trim).ifPresent(entity::setName);
        patch.description().map(this::trim).ifPresent(entity::setDescription);
        patch.shortDescription().map(this::trim).ifPresent(entity::setShortDescription);
        patch.publishStatus().ifPresent(status -> {
            entity.setPublishStatus(status.name());
            if (status == PublishStatus.PUBLISHED && entity.getPublishedAt() == null) {
                entity.setPublishedAt(now);
            }
            if (status == PublishStatus.DISCONTINUED && entity.getDiscontinuedAt() == null) {
                entity.setDiscontinuedAt(now);
            }
            if (status == PublishStatus.DISCONTINUED) {
                entity.setDiscontinued(true);
            } else if (previousStatus == PublishStatus.DISCONTINUED && patch.discontinued().isEmpty()) {
                entity.setDiscontinued(false);
                entity.setDiscontinuedAt(null);
            }
        });
        patch.active().ifPresent(entity::setActive);
        patch.featured().ifPresent(entity::setFeatured);
        patch.discontinued().ifPresent(discontinued -> {
            entity.setDiscontinued(discontinued);
            if (discontinued && entity.getDiscontinuedAt() == null) {
                entity.setDiscontinuedAt(now);
            } else if (!discontinued && !PublishStatus.DISCONTINUED.name().equals(entity.getPublishStatus())) {
                entity.setDiscontinuedAt(null);
            }
        });
        patch.material().map(this::trim).ifPresent(entity::setMaterial);
        patch.skiType().map(this::trim).ifPresent(entity::setSkiType);
        patch.difficultyLevel().map(this::trim).ifPresent(entity::setDifficultyLevel);
        patch.length().map(this::trim).ifPresent(entity::setLength);
        patch.width().map(this::trim).ifPresent(entity::setWidth);
        patch.weight().map(this::trim).ifPresent(entity::setWeight);
        patch.radius().map(this::trim).ifPresent(entity::setRadius);
        patch.flex().map(this::trim).ifPresent(entity::setFlex);
        patch.basePrice().ifPresent(entity::setBasePrice);
        patch.salePrice().ifPresent(entity::setSalePrice);
        patch.costPrice().ifPresent(entity::setCostPrice);
        entity.setUpdatedAt(now);
        entity.setLastSyncedAt(now);
    }

    private void replaceVariants(UUID productId, List<ProductDraft.VariantDraft> drafts, OffsetDateTime now) {
        List<ProductVariantEntity> existing = variantRepository.findByProductId(productId);
        Map<UUID, ProductVariantEntity> existingById = existing.stream()
                .collect(Collectors.toMap(ProductVariantEntity::getId, Function.identity()));
        Set<UUID> retained = new HashSet<>();
        List<ProductVariantEntity> toSave = new ArrayList<>();
        if (drafts != null) {
            for (ProductDraft.VariantDraft draft : drafts) {
                UUID id = Optional.ofNullable(draft.id()).orElseGet(() -> UlidCreator.getUlid().toUuid());
                ProductVariantEntity entity = existingById.get(id);
                if (entity == null) {
                    entity = new ProductVariantEntity();
                    entity.setId(id);
                    entity.setProductId(productId);
                    entity.setCreatedAt(now);
                    entity.setIngestedAt(now);
                    entity.setSourceSystem(SOURCE_SYSTEM);
                }
                applyVariant(entity, draft, now);
                toSave.add(entity);
                retained.add(id);
            }
        }
        variantRepository.saveAll(toSave);
        List<ProductVariantEntity> toDelete = existing.stream()
                .filter(entity -> !retained.contains(entity.getId()))
                .toList();
        if (!toDelete.isEmpty()) {
            variantRepository.deleteAll(toDelete);
        }
    }

    private void replaceImages(UUID productId, List<ProductDraft.ImageDraft> drafts, OffsetDateTime now) {
        List<ProductImageEntity> existing = imageRepository.findByProductIdOrderBySortOrderAsc(productId);
        Map<UUID, ProductImageEntity> existingById = existing.stream()
                .collect(Collectors.toMap(ProductImageEntity::getId, Function.identity()));
        Set<UUID> retained = new HashSet<>();
        List<ProductImageEntity> toSave = new ArrayList<>();
        if (drafts != null) {
            boolean hasPrimary = drafts.stream().anyMatch(ProductDraft.ImageDraft::primary);
            if (!drafts.isEmpty() && !hasPrimary) {
                throw new ProductValidationException(List.of("Exactly one primary image is required"));
            }
            for (ProductDraft.ImageDraft draft : drafts) {
                UUID id = Optional.ofNullable(draft.id()).orElseGet(() -> UlidCreator.getUlid().toUuid());
                ProductImageEntity entity = existingById.get(id);
                if (entity == null) {
                    entity = new ProductImageEntity();
                    entity.setId(id);
                    entity.setProductId(productId);
                    entity.setCreatedAt(now);
                    entity.setIngestedAt(now);
                    entity.setSourceSystem(SOURCE_SYSTEM);
                }
                applyImage(entity, draft, now);
                toSave.add(entity);
                retained.add(id);
            }
        }
        imageRepository.saveAll(toSave);
        List<ProductImageEntity> toDelete = existing.stream()
                .filter(entity -> !retained.contains(entity.getId()))
                .toList();
        if (!toDelete.isEmpty()) {
            imageRepository.deleteAll(toDelete);
        }
        ensurePrimaryAfterRemoval(productId, now);
    }

    private void replaceTags(UUID productId, List<String> tags, OffsetDateTime now) {
        tagRepository.deleteAllByProductId(productId);
        if (tags == null || tags.isEmpty()) {
            return;
        }
        List<ProductTagEntity> entities = tags.stream()
                .filter(StringUtils::hasText)
                .map(tag -> buildTagEntity(productId, tag.trim(), now))
                .distinct()
                .toList();
        if (!entities.isEmpty()) {
            tagRepository.saveAll(entities);
        }
    }

    private void replaceSpecs(UUID productId, Map<String, String> specs, OffsetDateTime now) {
        specRepository.deleteAllByProductId(productId);
        if (specs == null || specs.isEmpty()) {
            return;
        }
        List<ProductAdditionalSpecEntity> entities = specs.entrySet().stream()
                .filter(entry -> StringUtils.hasText(entry.getKey()))
                .map(entry -> buildSpecEntity(productId, entry.getKey().trim(), entry.getValue(), now))
                .toList();
        if (!entities.isEmpty()) {
            specRepository.saveAll(entities);
        }
    }

    private ProductVariantEntity toVariantEntity(UUID productId, ProductDraft.VariantDraft draft, OffsetDateTime now) {
        ProductVariantEntity entity = new ProductVariantEntity();
        entity.setId(Optional.ofNullable(draft.id()).orElseGet(() -> UlidCreator.getUlid().toUuid()));
        entity.setProductId(productId);
        entity.setCreatedAt(now);
        entity.setIngestedAt(now);
        entity.setSourceSystem(SOURCE_SYSTEM);
        applyVariant(entity, draft, now);
        return entity;
    }

    private void applyVariant(ProductVariantEntity entity, ProductDraft.VariantDraft draft, OffsetDateTime now) {
        entity.setVariantType(trim(draft.variantType()));
        entity.setVariantValue(trim(draft.variantValue()));
        entity.setSku(trim(draft.sku()));
        entity.setAdditionalPrice(draft.additionalPrice());
        entity.setDefaultVariant(draft.defaultVariant());
        entity.setStockQuantity(draft.stockQuantity());
        entity.setUpdatedAt(now);
        entity.setLastSyncedAt(now);
    }

    private ProductVariant toDomainVariant(ProductVariantEntity entity) {
        return new ProductVariant(
                entity.getId(),
                entity.getProductId(),
                entity.getVariantType(),
                entity.getVariantValue(),
                entity.getSku(),
                entity.getAdditionalPrice(),
                entity.isDefaultVariant(),
                entity.getStockQuantity(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }

    private ProductImageEntity toImageEntity(UUID productId, ProductDraft.ImageDraft draft, OffsetDateTime now) {
        ProductImageEntity entity = new ProductImageEntity();
        entity.setId(Optional.ofNullable(draft.id()).orElseGet(() -> UlidCreator.getUlid().toUuid()));
        entity.setProductId(productId);
        entity.setCreatedAt(now);
        entity.setIngestedAt(now);
        entity.setSourceSystem(SOURCE_SYSTEM);
        applyImage(entity, draft, now);
        return entity;
    }

    private void applyImage(ProductImageEntity entity, ProductDraft.ImageDraft draft, OffsetDateTime now) {
        entity.setImageUrl(trim(draft.imageUrl()));
        entity.setAltText(trim(draft.altText()));
        entity.setImageType(trim(draft.imageType()));
        entity.setSortOrder(draft.sortOrder());
        entity.setPrimary(draft.primary());
        entity.setEtag(trim(draft.etag()));
        entity.setUpdatedAt(now);
        entity.setLastSyncedAt(now);
    }

    private ProductTagEntity buildTagEntity(UUID productId, String tag, OffsetDateTime now) {
        ProductTagEntity entity = new ProductTagEntity();
        entity.setId(new ProductTagId(productId, tag));
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        entity.setIngestedAt(now);
        entity.setLastSyncedAt(now);
        entity.setSourceSystem(SOURCE_SYSTEM);
        return entity;
    }

    private ProductAdditionalSpecEntity buildSpecEntity(UUID productId, String key, String value, OffsetDateTime now) {
        ProductAdditionalSpecEntity entity = new ProductAdditionalSpecEntity();
        entity.setId(new ProductAdditionalSpecId(productId, key));
        entity.setSpecValue(value);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        entity.setIngestedAt(now);
        entity.setLastSyncedAt(now);
        entity.setSourceSystem(SOURCE_SYSTEM);
        return entity;
    }

    private void validateVariantDraft(UUID productId, ProductDraft.VariantDraft draft, UUID currentVariantId) {
        List<String> errors = new ArrayList<>();
        if (!StringUtils.hasText(draft.variantType())) {
            errors.add("Variant type must not be blank");
        }
        if (!StringUtils.hasText(draft.variantValue())) {
            errors.add("Variant value must not be blank");
        }
        if (draft.defaultVariant()) {
            boolean otherDefaultExists = variantRepository.findByProductId(productId).stream()
                    .anyMatch(entity -> entity.isDefaultVariant() && !Objects.equals(entity.getId(), currentVariantId));
            if (otherDefaultExists) {
                errors.add("Only one default variant can be specified");
            }
        }
        if (!errors.isEmpty()) {
            throw new ProductValidationException(errors);
        }
    }

    private void validateImageDraft(UUID productId, ProductDraft.ImageDraft draft, UUID currentImageId) {
        List<String> errors = new ArrayList<>();
        if (!StringUtils.hasText(draft.imageUrl())) {
            errors.add("Image URL must not be blank");
        }
        if (draft.primary()) {
            List<ProductImageEntity> existing = imageRepository.findByProductIdOrderBySortOrderAsc(productId);
            boolean otherPrimary = existing.stream()
                    .anyMatch(entity -> entity.isPrimary() && !Objects.equals(entity.getId(), currentImageId));
            if (!existing.isEmpty() && otherPrimary) {
                // demotion handled later; no error
            }
        }
        if (!errors.isEmpty()) {
            throw new ProductValidationException(errors);
        }
    }

    private void verifyExpectedVersion(ProductEntity entity, ProductOperationContext context) {
        if (context == null) {
            return;
        }
        context.expectedVersion().ifPresent(expected -> {
            long current = Optional.ofNullable(entity.getVersion()).map(Integer::longValue).orElse(0L);
            if (current != expected) {
                throw new ProductConflictException("version", "expected=%d, actual=%d".formatted(expected, current));
            }
        });
    }

    private void demotePrimaryImages(UUID productId, OffsetDateTime now) {
        List<ProductImageEntity> existing = imageRepository.findByProductIdOrderBySortOrderAsc(productId).stream()
                .filter(ProductImageEntity::isPrimary)
                .toList();
        if (existing.isEmpty()) {
            return;
        }
        existing.forEach(entity -> {
            entity.setPrimary(false);
            entity.setUpdatedAt(now);
            entity.setLastSyncedAt(now);
        });
        imageRepository.saveAll(existing);
    }

    private void ensurePrimaryExists(UUID productId) {
        boolean hasPrimary = imageRepository.findByProductIdOrderBySortOrderAsc(productId).stream()
                .anyMatch(ProductImageEntity::isPrimary);
        if (!hasPrimary) {
            throw new ProductValidationException(List.of("Exactly one primary image is required"));
        }
    }

    private void ensurePrimaryAfterRemoval(UUID productId, OffsetDateTime now) {
        List<ProductImageEntity> images = imageRepository.findByProductIdOrderBySortOrderAsc(productId);
        if (images.isEmpty()) {
            return;
        }
        boolean hasPrimary = images.stream().anyMatch(ProductImageEntity::isPrimary);
        if (!hasPrimary) {
            ProductImageEntity first = images.get(0);
            first.setPrimary(true);
            first.setUpdatedAt(now);
            first.setLastSyncedAt(now);
            imageRepository.save(first);
        }
    }

    private void touchProduct(ProductEntity product, OffsetDateTime now) {
        product.setUpdatedAt(now);
        product.setLastSyncedAt(now);
        productRepository.save(product);
    }

    private void emitProductCreated(
            ProductAggregate aggregate,
            ProductEventPayload payload,
            ProductChangeSet changeSet,
            ProductOperationContext context) {
        publishEvent(EVENT_PRODUCT_CREATED, new ProductCreatedEvent(SOURCE_SYSTEM, payload, changeSet), aggregate, context);
        sendCatalogCommand(aggregate, payload, changeSet, ProductCatalogCommand.CommandType.CREATE, null, context);
    }

    private void emitProductUpdated(
            ProductAggregate aggregate,
            ProductEventPayload payload,
            ProductChangeSet changeSet,
            ProductOperationContext context) {
        publishEvent(EVENT_PRODUCT_UPDATED, new ProductUpdatedEvent(SOURCE_SYSTEM, payload, changeSet), aggregate, context);
        sendCatalogCommand(aggregate, payload, changeSet, ProductCatalogCommand.CommandType.UPDATE, null, context);
    }

    private void emitProductDeactivated(
            ProductAggregate aggregate,
            ProductEventPayload payload,
            ProductChangeSet changeSet,
            ProductOperationContext context) {
        OffsetDateTime deactivatedAt = aggregate.discontinuedAt() != null ? aggregate.discontinuedAt() : nowUtc();
        ProductDeactivatedEvent event = new ProductDeactivatedEvent(
                SOURCE_SYSTEM,
                aggregate.id(),
                aggregate.sku(),
                deactivatedAt,
                changeSet);
        publishEvent(EVENT_PRODUCT_DEACTIVATED, event, aggregate, context);
        sendCatalogCommand(aggregate, payload, changeSet, ProductCatalogCommand.CommandType.DEACTIVATE, null, context);
    }

    private void emitVariantChanged(
            ProductAggregate aggregate,
            ProductEventPayload payload,
            ProductVariant variant,
            ChangeType changeType,
            ProductChangeSet changeSet,
            ProductOperationContext context) {
        ProductVariantChangedEvent event = new ProductVariantChangedEvent(
                SOURCE_SYSTEM,
                changeType,
                aggregate.id(),
                payload,
                variant,
                nowUtc(),
                changeSet);
        publishEvent(EVENT_PRODUCT_VARIANT_CHANGED, event, aggregate, context);
        sendCatalogCommand(
                aggregate,
                payload,
                changeSet,
                ProductCatalogCommand.CommandType.VARIANT_CHANGED,
                variant,
                context);
    }

    private void sendCatalogCommand(
            ProductAggregate aggregate,
            ProductEventPayload payload,
            ProductChangeSet changeSet,
            ProductCatalogCommand.CommandType commandType,
            ProductVariant variant,
            ProductOperationContext context) {
        ProductCatalogCommand command = new ProductCatalogCommand(
                aggregate.id(),
                aggregate.sku(),
                commandType,
                SOURCE_SYSTEM,
                payload,
                changeSet,
                Optional.ofNullable(variant),
                nowUtc(),
                correlationId(context),
                traceId(context));
        catalogCommandGateway.send(command);
    }

    private void publishEvent(String eventType, Object payload, ProductAggregate aggregate, ProductOperationContext context) {
        outboxService.enqueue(
                AGGREGATE_TYPE,
                aggregate.id().toString(),
                eventType,
                payload,
                correlationId(context),
                traceId(context));
    }

    private ProductEventPayload toEventPayload(ProductAggregate aggregate) {
        return new ProductEventPayload(
                aggregate.id(),
                aggregate.sku(),
                aggregate.name(),
                aggregate.brand().id(),
                aggregate.category().id(),
                aggregate.publishStatus(),
                aggregate.active(),
                aggregate.featured(),
                aggregate.discontinued(),
                aggregate.shadowCopy(),
                aggregate.basePrice(),
                aggregate.salePrice(),
                aggregate.costPrice(),
                aggregate.updatedAt(),
                aggregate.version());
    }

    private void evictSku(String previousSku, String currentSku) {
        if (previousSku != null && !previousSku.equalsIgnoreCase(currentSku)) {
            cachePort.evictBySkus(List.of(previousSku, currentSku));
        } else if (currentSku != null) {
            cachePort.evictBySku(currentSku);
        }
    }

    private void ensureTransitionAllowed(PublishStatus current, PublishStatus target) {
        if (target == null) {
            throw new ProductValidationException(List.of("Publish status is required"));
        }
        if (!current.canTransitionTo(target)) {
            throw new ProductValidationException(List.of(
                    "Cannot transition publish status from %s to %s".formatted(current, target)));
        }
    }

    private String correlationId(ProductOperationContext context) {
        return context == null ? null : context.correlationId().orElse(null);
    }

    private String traceId(ProductOperationContext context) {
        return context == null ? null : context.traceId().orElse(null);
    }

    private OffsetDateTime nowUtc() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    private String trim(String value) {
        return value == null ? null : value.trim();
    }
}
