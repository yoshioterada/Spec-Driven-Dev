package com.skishop.platform.product.application.model;

import com.skishop.platform.product.domain.model.PublishStatus;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

public record ProductSearchCriteria(
        Optional<UUID> brandId,
        Optional<UUID> categoryId,
        Optional<String> query,
        Optional<PublishStatus> publishStatus,
        Optional<Boolean> active,
        Optional<BigDecimal> priceMin,
        Optional<BigDecimal> priceMax,
        SortField sortField,
        SortDirection sortDirection,
        int limit,
        Optional<ProductSearchCursor> cursor) {

    public ProductSearchCriteria {
        brandId = brandId == null ? Optional.empty() : brandId;
        categoryId = categoryId == null ? Optional.empty() : categoryId;
        query = query == null ? Optional.empty() : query;
        publishStatus = publishStatus == null ? Optional.empty() : publishStatus;
        active = active == null ? Optional.empty() : active;
        priceMin = priceMin == null ? Optional.empty() : priceMin;
        priceMax = priceMax == null ? Optional.empty() : priceMax;
        cursor = cursor == null ? Optional.empty() : cursor;
    }

    public enum SortField {
        NAME,
        PRICE,
        CREATED_AT
    }

    public enum SortDirection {
        ASC,
        DESC
    }

    public record ProductSearchCursor(String sortValue, UUID productId) {}
}
