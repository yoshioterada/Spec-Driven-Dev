package com.skishop.platform.product.application.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Optional;

public record CatalogProductPage(
        @JsonProperty("items") List<CatalogProductPayload> products,
        @JsonProperty("next_cursor") String nextCursor) {

    public CatalogProductPage {
        products = products == null ? List.of() : List.copyOf(products);
    }

    public boolean hasMore() {
        return nextCursor != null && !nextCursor.isBlank();
    }

    public Optional<String> nextCursorOptional() {
        return Optional.ofNullable(nextCursor).filter(cursor -> !cursor.isBlank());
    }
}
