package com.skishop.platform.inventory.infrastructure.persistence.repository;

import com.skishop.platform.inventory.infrastructure.persistence.entity.StockSnapshotEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StockSnapshotRepository extends JpaRepository<StockSnapshotEntity, String> {
    List<StockSnapshotEntity> findTop10BySkuOrderBySnapshotTimeDesc(String sku);
}
