package com.skishop.platform.product.infrastructure.persistence.repository;

import com.skishop.platform.product.infrastructure.persistence.entity.CategoryEntity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CategoryJpaRepository extends JpaRepository<CategoryEntity, UUID> {

    Optional<CategoryEntity> findByPathIgnoreCase(String path);
}
