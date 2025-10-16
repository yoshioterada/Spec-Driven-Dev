package com.skishop.platform.inventory.infrastructure.persistence.repository;

import com.skishop.platform.inventory.infrastructure.persistence.entity.StockAdjustmentEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StockAdjustmentRepository extends JpaRepository<StockAdjustmentEntity, String> {

    List<StockAdjustmentEntity> findBySkuIgnoreCaseAndWarehouseIdIgnoreCase(String sku, String warehouseId);
}
