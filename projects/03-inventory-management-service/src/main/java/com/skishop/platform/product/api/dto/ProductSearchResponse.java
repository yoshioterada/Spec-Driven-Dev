package com.skishop.platform.product.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProductSearchResponse(
        List<ProductSummaryResponse> items,
        String nextCursor,
        boolean hasNext) {}
