package com.skishop.platform.product.domain.validation;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.skishop.platform.product.application.model.ProductDraft;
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
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ProductValidatorTest {

    @Mock
    private ProductJpaRepository productRepository;

    @Mock
    private BrandJpaRepository brandRepository;

    @Mock
    private CategoryJpaRepository categoryRepository;

    private ProductValidator validator;

    @BeforeEach
    void setUp() {
        validator = new ProductValidator(productRepository, brandRepository, categoryRepository);
    }

    @Test
    void validateForCreate_whenSkuExists_throwsConflict() {
        ProductDraft draft = sampleDraft();
        ProductEntity existing = new ProductEntity();
        existing.setId(UUID.randomUUID());
        when(productRepository.findBySkuIgnoreCase("SKU-123"))
                .thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> validator.validateForCreate(draft))
                .isInstanceOf(ProductConflictException.class)
                .hasMessageContaining("SKU-123");
    }

    @Test
    void validateForCreate_whenBrandInactive_throwsValidation() {
        ProductDraft draft = sampleDraft();
        UUID brandId = draft.brandId();
        BrandEntity brand = new BrandEntity();
        brand.setId(brandId);
        brand.setActive(false);
        when(productRepository.findBySkuIgnoreCase("SKU-123")).thenReturn(Optional.empty());
        when(brandRepository.findById(brandId)).thenReturn(Optional.of(brand));
        CategoryEntity category = new CategoryEntity();
        category.setId(draft.categoryId());
        category.setActive(true);
        when(categoryRepository.findById(draft.categoryId())).thenReturn(Optional.of(category));

        assertThatThrownBy(() -> validator.validateForCreate(draft))
                .isInstanceOf(ProductValidationException.class)
                .hasMessageContaining("Product validation failed");
    }

    private ProductDraft sampleDraft() {
        UUID brandId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();
        return new ProductDraft(
                "SKU-123",
                "Racer 170",
                "High performance ski",
                "Race",
                brandId,
                categoryId,
                PublishStatus.DRAFT,
                true,
                false,
                false,
                false,
                "WOOD",
                "ALPINE",
                "ADVANCED",
                "170cm",
                "90mm",
                "1500g",
                "18m",
                "MEDIUM",
                new BigDecimal("599.99"),
                new BigDecimal("549.99"),
                new BigDecimal("300.00"),
                1L,
                now,
                null,
                List.of(new ProductDraft.VariantDraft(UUID.randomUUID(), "length", "170", "SKU-123-170", BigDecimal.ZERO, true, 5)),
                List.of(new ProductDraft.ImageDraft(UUID.randomUUID(), "https://cdn.example/skis.jpg", "Hero", "hero", 1, true, "etag")),
                List.of("all-mountain"),
                Map.of("terrain", "all-mountain"));
    }

    private BrandEntity activeBrand(UUID brandId) {
        BrandEntity brand = new BrandEntity();
        brand.setId(brandId);
        brand.setActive(true);
        brand.setName("Atomic");
        return brand;
    }

    private CategoryEntity activeCategory(UUID categoryId) {
        CategoryEntity category = new CategoryEntity();
        category.setId(categoryId);
        category.setActive(true);
        category.setName("Skis");
        category.setPath("/skis");
        category.setLevel(1);
        return category;
    }
}
