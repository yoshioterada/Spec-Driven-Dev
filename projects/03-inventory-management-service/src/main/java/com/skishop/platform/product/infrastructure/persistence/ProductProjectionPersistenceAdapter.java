package com.skishop.platform.product.infrastructure.persistence;

import com.skishop.platform.product.application.port.out.ProductCachePort;
import com.skishop.platform.product.application.port.out.ProductProjectionPort;
import com.skishop.platform.product.domain.model.ProductProjection;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductEntity;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductJpaRepository;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.transaction.annotation.Transactional;

@Transactional(readOnly = true, transactionManager = "productTransactionManager")
public class ProductProjectionPersistenceAdapter implements ProductProjectionPort {

    private final ProductJpaRepository productRepository;
    private final ProductCachePort cachePort;

    public ProductProjectionPersistenceAdapter(ProductJpaRepository productRepository, ProductCachePort cachePort) {
        this.productRepository = productRepository;
        this.cachePort = cachePort;
    }

    @Override
    public Optional<ProductProjection> findBySku(String sku) {
        if (sku == null || sku.isBlank()) {
            return Optional.empty();
        }
        return cachePort.getBySku(sku).or(() -> productRepository
                .findBySkuIgnoreCase(sku)
                .map(this::map)
                .map(projection -> {
                    cachePort.put(projection);
                    return projection;
                }));
    }

    @Override
    public List<ProductProjection> findBySkus(Collection<String> skus) {
        if (skus == null || skus.isEmpty()) {
            return List.of();
        }
        Map<String, ProductProjection> cached = skus.stream()
                .map(cachePort::getBySku)
                .flatMap(Optional::stream)
                .collect(Collectors.toMap(projection -> projection.sku().toLowerCase(Locale.ROOT), p -> p));

        List<String> missing = skus.stream()
                .map(sku -> sku == null ? null : sku.toLowerCase(Locale.ROOT))
                .filter(sku -> sku != null && !cached.containsKey(sku))
                .distinct()
                .toList();

        if (!missing.isEmpty()) {
            productRepository.findBySkusLowercase(missing).stream()
                    .map(this::map)
                    .forEach(projection -> {
                        cachePort.put(projection);
                        cached.put(projection.sku().toLowerCase(Locale.ROOT), projection);
                    });
        }
    return skus.stream()
        .map(sku -> sku == null ? null : cached.get(sku.toLowerCase(Locale.ROOT)))
        .filter(Objects::nonNull)
        .collect(Collectors.toList());
    }

    private ProductProjection map(ProductEntity entity) {
        OffsetDateTime ingestedAt = entity.getIngestedAt();
        OffsetDateTime lastSyncedAt = entity.getLastSyncedAt();
        return new ProductProjection(
                entity.getId().toString(),
                entity.getSku(),
                entity.getName(),
                entity.getCategoryId().toString(),
                entity.getBrandId().toString(),
                entity.isActive(),
                entity.getPublishStatus(),
                ingestedAt,
                lastSyncedAt);
    }
}
