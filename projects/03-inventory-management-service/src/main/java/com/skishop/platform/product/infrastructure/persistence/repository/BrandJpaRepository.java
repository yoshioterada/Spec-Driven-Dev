package com.skishop.platform.product.infrastructure.persistence.repository;

import com.skishop.platform.product.infrastructure.persistence.entity.BrandEntity;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface BrandJpaRepository extends JpaRepository<BrandEntity, UUID> {}
