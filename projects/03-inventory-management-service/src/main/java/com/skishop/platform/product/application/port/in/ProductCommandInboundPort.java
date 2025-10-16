package com.skishop.platform.product.application.port.in;

import com.skishop.platform.product.application.model.ProductDraft;
import com.skishop.platform.product.application.model.ProductOperationContext;
import com.skishop.platform.product.application.model.ProductPatch;
import com.skishop.platform.product.domain.model.ProductAggregate;
import java.util.UUID;

public interface ProductCommandInboundPort {

    ProductAggregate createProduct(ProductDraft draft, ProductOperationContext context);

    ProductAggregate updateProduct(UUID productId, ProductDraft draft, ProductOperationContext context);

    ProductAggregate patchProduct(UUID productId, ProductPatch patch, ProductOperationContext context);

    void deleteProduct(UUID productId, ProductOperationContext context);

    ProductAggregate addVariant(UUID productId, ProductDraft.VariantDraft variant, ProductOperationContext context);

    ProductAggregate updateVariant(UUID productId, UUID variantId, ProductDraft.VariantDraft variant, ProductOperationContext context);

    ProductAggregate removeVariant(UUID productId, UUID variantId, ProductOperationContext context);

    ProductAggregate addImage(UUID productId, ProductDraft.ImageDraft image, ProductOperationContext context);

    ProductAggregate updateImage(UUID productId, UUID imageId, ProductDraft.ImageDraft image, ProductOperationContext context);

    ProductAggregate removeImage(UUID productId, UUID imageId, ProductOperationContext context);

    ProductAggregate replaceTags(UUID productId, java.util.List<String> tags, ProductOperationContext context);

    ProductAggregate replaceAdditionalSpecs(UUID productId, java.util.Map<String, String> specs, ProductOperationContext context);
}
