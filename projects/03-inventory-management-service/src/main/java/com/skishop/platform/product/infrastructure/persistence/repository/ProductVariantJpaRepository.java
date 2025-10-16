package com.skishop.platform.product.infrastructure.persistence.repository;

import com.skishop.platform.product.infrastructure.persistence.entity.ProductVariantEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface ProductVariantJpaRepository extends JpaRepository<ProductVariantEntity, UUID> {

    List<ProductVariantEntity> findByProductId(UUID productId);

    @Modifying
    @Query("delete from ProductVariantEntity v where v.productId = :productId")
    void deleteAllByProductId(@Param("productId") UUID productId);
}
