package com.skishop.platform.inventory.infrastructure.persistence.repository;

import com.skishop.platform.inventory.infrastructure.persistence.entity.BundleComponentEntity;
import com.skishop.platform.inventory.infrastructure.persistence.entity.BundleEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BundleComponentRepository extends JpaRepository<BundleComponentEntity, String> {

    List<BundleComponentEntity> findByBundle(BundleEntity bundle);

    void deleteByBundle(BundleEntity bundle);
}
