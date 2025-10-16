package com.skishop.platform.product.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Embeddable
public class ProductAdditionalSpecId implements Serializable {

    private static final long serialVersionUID = 1L;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "spec_key", nullable = false)
    private String specKey;

    public ProductAdditionalSpecId() {}

    public ProductAdditionalSpecId(UUID productId, String specKey) {
        this.productId = productId;
        this.specKey = specKey;
    }

    public UUID getProductId() {
        return productId;
    }

    public void setProductId(UUID productId) {
        this.productId = productId;
    }

    public String getSpecKey() {
        return specKey;
    }

    public void setSpecKey(String specKey) {
        this.specKey = specKey;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ProductAdditionalSpecId that)) {
            return false;
        }
        return Objects.equals(productId, that.productId) && Objects.equals(specKey, that.specKey);
    }

    @Override
    public int hashCode() {
        return Objects.hash(productId, specKey);
    }
}
