package com.skishop.platform.product.infrastructure.cache;

import com.skishop.platform.product.application.port.out.ProductCachePort;
import com.skishop.platform.product.domain.model.ProductProjection;
import com.skishop.platform.inventory.support.CacheNames;
import java.util.Collection;
import java.util.Optional;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.lang.Nullable;

public class RedisProductCacheAdapter implements ProductCachePort {

    private final CacheManager cacheManager;

    public RedisProductCacheAdapter(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    @Override
    public Optional<ProductProjection> getBySku(String sku) {
        Cache cache = cacheManager.getCache(CacheNames.PRODUCT_BY_SKU);
        if (cache == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(cache.get(skuKey(sku), ProductProjection.class));
    }

    @Override
    public void put(ProductProjection projection) {
        Cache cache = cacheManager.getCache(CacheNames.PRODUCT_BY_SKU);
        if (cache != null) {
            cache.put(skuKey(projection.sku()), projection);
        }
    }

    @Override
    public void evictBySku(String sku) {
        Cache cache = cacheManager.getCache(CacheNames.PRODUCT_BY_SKU);
        if (cache != null) {
            cache.evictIfPresent(skuKey(sku));
        }
    }

    @Override
    public void evictBySkus(Collection<String> skus) {
        Cache cache = cacheManager.getCache(CacheNames.PRODUCT_BY_SKU);
        if (cache == null) {
            return;
        }
        skus.stream().map(this::skuKey).forEach(cache::evictIfPresent);
    }

    @Override
    public void evictSearchResults() {
        Cache cache = cacheManager.getCache(CacheNames.PRODUCT_LIST_BY_CURSOR);
        if (cache != null) {
            cache.clear();
        }
    }

    private String skuKey(@Nullable String sku) {
        return sku == null ? "" : sku.toLowerCase();
    }
}
