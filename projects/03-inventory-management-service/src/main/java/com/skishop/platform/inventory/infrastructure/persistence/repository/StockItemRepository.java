package com.skishop.platform.inventory.infrastructure.persistence.repository;

import com.skishop.platform.inventory.infrastructure.persistence.entity.StockItemEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StockItemRepository extends JpaRepository<StockItemEntity, String>, JpaSpecificationExecutor<StockItemEntity> {
    List<StockItemEntity> findBySkuIgnoreCase(String sku);

    Optional<StockItemEntity> findBySkuIgnoreCaseAndWarehouseIdIgnoreCase(String sku, String warehouseId);

    @Query(
        value = """
            select *
            from inventory.stock_item
            where lower(sku) = lower(:sku)
              and lower(warehouse_id) = lower(:warehouseId)
            for update skip locked
            """,
        nativeQuery = true)
    Optional<StockItemEntity> lockBySkuAndWarehouse(
        @Param("sku") String sku, @Param("warehouseId") String warehouseId);
}
