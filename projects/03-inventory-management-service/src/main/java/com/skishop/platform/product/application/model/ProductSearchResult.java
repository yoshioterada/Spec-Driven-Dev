package com.skishop.platform.product.application.model;

import java.util.List;

public record ProductSearchResult(
        List<ProductSummary> items,
        String nextCursor,
        boolean hasNext) {}
