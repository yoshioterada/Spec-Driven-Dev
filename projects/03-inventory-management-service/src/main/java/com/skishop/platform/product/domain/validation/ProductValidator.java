package com.skishop.platform.product.domain.validation;

import com.skishop.platform.product.application.model.ProductDraft;
import com.skishop.platform.product.application.model.ProductPatch;
import com.skishop.platform.product.domain.exception.ProductConflictException;
import com.skishop.platform.product.domain.exception.ProductValidationException;
import com.skishop.platform.product.domain.model.PublishStatus;
import com.skishop.platform.product.infrastructure.persistence.entity.BrandEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.CategoryEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductEntity;
import com.skishop.platform.product.infrastructure.persistence.repository.BrandJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.CategoryJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductJpaRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Component
@Transactional(readOnly = true, transactionManager = "productTransactionManager")
public class ProductValidator {

    private final ProductJpaRepository productRepository;
    private final BrandJpaRepository brandRepository;
    private final CategoryJpaRepository categoryRepository;

    public ProductValidator(
            ProductJpaRepository productRepository,
            BrandJpaRepository brandRepository,
            CategoryJpaRepository categoryRepository) {
        this.productRepository = productRepository;
        this.brandRepository = brandRepository;
        this.categoryRepository = categoryRepository;
    }

    public void validateForCreate(ProductDraft draft) {
        List<String> errors = new ArrayList<>();
        if (!StringUtils.hasText(draft.sku())) {
            errors.add("SKU must not be blank");
        } else {
            validateSkuUniqueness(draft.sku().trim(), null);
        }
        validateCommon(draft, errors);
        if (!errors.isEmpty()) {
            throw new ProductValidationException(errors);
        }
    }

    public void validateForUpdate(UUID productId, ProductDraft draft) {
        List<String> errors = new ArrayList<>();
        if (!StringUtils.hasText(draft.sku())) {
            errors.add("SKU must not be blank");
        } else {
            validateSkuUniqueness(draft.sku().trim(), productId);
        }
        validateCommon(draft, errors);
        if (!errors.isEmpty()) {
            throw new ProductValidationException(errors);
        }
    }

    public void validatePatch(UUID productId, ProductPatch patch, ProductEntity existing) {
        ProductDraft merged = merge(existing, patch);
        validateForUpdate(productId, merged);
    }

    private void validateSkuUniqueness(String sku, UUID currentProductId) {
        Optional<ProductEntity> existing = productRepository.findBySkuIgnoreCase(sku);
        if (existing.isPresent() && (currentProductId == null || !existing.get().getId().equals(currentProductId))) {
            throw new ProductConflictException("sku", sku);
        }
    }

    private void validateCommon(ProductDraft draft, List<String> errors) {
        if (!StringUtils.hasText(draft.name())) {
            errors.add("Name must not be blank");
        }
        if (draft.brandId() == null) {
            errors.add("Brand identifier is required");
        } else {
            BrandEntity brand = brandRepository.findById(draft.brandId()).orElse(null);
            if (brand == null || !brand.isActive()) {
                errors.add("Brand is not active or does not exist");
            }
        }
        if (draft.categoryId() == null) {
            errors.add("Category identifier is required");
        } else {
            CategoryEntity category = categoryRepository.findById(draft.categoryId()).orElse(null);
            if (category == null || !category.isActive()) {
                errors.add("Category is not active or does not exist");
            }
        }
        validatePricing(draft.basePrice(), draft.salePrice(), draft.costPrice(), errors);
        validatePublishStatus(draft.publishStatus(), errors);
        validateVariants(draft, errors);
        validateImages(draft, errors);
    }

    private void validatePricing(BigDecimal basePrice, BigDecimal salePrice, BigDecimal costPrice, List<String> errors) {
        if (basePrice == null || basePrice.signum() < 0) {
            errors.add("Base price must be non-negative");
        }
        if (salePrice != null && basePrice != null && salePrice.compareTo(basePrice) > 0) {
            errors.add("Sale price cannot exceed base price");
        }
        if (costPrice != null && basePrice != null && costPrice.compareTo(basePrice) > 0) {
            errors.add("Cost price cannot exceed base price");
        }
    }

    private void validatePublishStatus(PublishStatus status, List<String> errors) {
        if (status == null) {
            errors.add("Publish status is required");
        }
    }

    private void validateVariants(ProductDraft draft, List<String> errors) {
        if (draft.variants() == null || draft.variants().isEmpty()) {
            return;
        }
        long defaultCount = draft.variants().stream().filter(ProductDraft.VariantDraft::defaultVariant).count();
        if (defaultCount > 1) {
            errors.add("Only one default variant can be specified");
        }
    draft.variants().stream()
        .filter(variant -> !StringUtils.hasText(variant.variantType()))
        .findFirst()
        .ifPresent(variant -> errors.add("Variant type must not be blank"));
    draft.variants().stream()
        .filter(variant -> !StringUtils.hasText(variant.variantValue()))
        .findFirst()
        .ifPresent(variant -> errors.add("Variant value must not be blank"));
    }

    private void validateImages(ProductDraft draft, List<String> errors) {
        if (draft.images() == null || draft.images().isEmpty()) {
            return;
        }
        long primaryCount = draft.images().stream().filter(ProductDraft.ImageDraft::primary).count();
        if (primaryCount != 1) {
            errors.add("Exactly one primary image is required");
        }
    draft.images().stream()
        .filter(image -> !StringUtils.hasText(image.imageUrl()))
        .findFirst()
        .ifPresent(image -> errors.add("Image URL must not be blank"));
    }

    private ProductDraft merge(ProductEntity entity, ProductPatch patch) {
    PublishStatus status = patch.publishStatus()
        .orElseGet(() -> PublishStatus.from(entity.getPublishStatus()));
    return new ProductDraft(
        entity.getSku(),
        patch.name().orElse(entity.getName()),
        patch.description().orElse(entity.getDescription()),
        patch.shortDescription().orElse(entity.getShortDescription()),
        entity.getBrandId(),
        entity.getCategoryId(),
        status,
        patch.active().orElse(entity.isActive()),
        patch.featured().orElse(entity.isFeatured()),
        patch.discontinued().orElse(entity.isDiscontinued()),
        entity.isShadowCopy(),
        patch.material().orElse(entity.getMaterial()),
        patch.skiType().orElse(entity.getSkiType()),
        patch.difficultyLevel().orElse(entity.getDifficultyLevel()),
        patch.length().orElse(entity.getLength()),
        patch.width().orElse(entity.getWidth()),
        patch.weight().orElse(entity.getWeight()),
        patch.radius().orElse(entity.getRadius()),
        patch.flex().orElse(entity.getFlex()),
        patch.basePrice().orElse(entity.getBasePrice()),
        patch.salePrice().orElse(entity.getSalePrice()),
        patch.costPrice().orElse(entity.getCostPrice()),
        entity.getCatalogVersion(),
        entity.getPublishedAt(),
        entity.getDiscontinuedAt(),
        List.of(),
        List.of(),
        List.of(),
        java.util.Map.of());
    }
}
