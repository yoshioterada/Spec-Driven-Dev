package com.skishop.platform.product.infrastructure.persistence.repository;

import com.skishop.platform.product.infrastructure.persistence.entity.ProductTagEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductTagId;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface ProductTagJpaRepository extends JpaRepository<ProductTagEntity, ProductTagId> {

    List<ProductTagEntity> findByIdProductId(UUID productId);

    @Modifying
    @Query("delete from ProductTagEntity t where t.id.productId = :productId")
    void deleteAllByProductId(@Param("productId") UUID productId);
}
