package com.skishop.platform.inventory.infrastructure.persistence.repository;

import com.skishop.platform.inventory.infrastructure.persistence.entity.BundleEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BundleRepository extends JpaRepository<BundleEntity, String> {

    Optional<BundleEntity> findByBundleSkuIgnoreCase(String bundleSku);
}
