package com.skishop.platform.product.infrastructure.persistence.repository;

import com.skishop.platform.product.infrastructure.persistence.entity.ProductAdditionalSpecEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductAdditionalSpecId;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface ProductAdditionalSpecJpaRepository extends JpaRepository<ProductAdditionalSpecEntity, ProductAdditionalSpecId> {

    List<ProductAdditionalSpecEntity> findByIdProductId(UUID productId);

    @Modifying
    @Query("delete from ProductAdditionalSpecEntity s where s.id.productId = :productId")
    void deleteAllByProductId(@Param("productId") UUID productId);
}
