package com.skishop.platform.product.application.port.in;

import com.skishop.platform.product.application.model.ProductSearchCriteria;
import com.skishop.platform.product.application.model.ProductSearchResult;
import com.skishop.platform.product.domain.model.ProductAggregate;
import java.util.Optional;
import java.util.UUID;

public interface ProductQueryInboundPort {

    Optional<ProductAggregate> findById(UUID productId);

    ProductSearchResult search(ProductSearchCriteria criteria);
}
