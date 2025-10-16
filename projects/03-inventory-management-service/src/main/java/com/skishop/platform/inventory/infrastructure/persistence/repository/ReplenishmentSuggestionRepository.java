package com.skishop.platform.inventory.infrastructure.persistence.repository;

import com.skishop.platform.inventory.infrastructure.persistence.entity.ReplenishmentSuggestionEntity;
import com.skishop.platform.inventory.infrastructure.persistence.entity.ReplenishmentSuggestionEntity.Status;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReplenishmentSuggestionRepository extends JpaRepository<ReplenishmentSuggestionEntity, String> {

    Optional<ReplenishmentSuggestionEntity> findBySkuIgnoreCaseAndWarehouseIdIgnoreCaseAndStatus(
            String sku, String warehouseId, Status status);

    Page<ReplenishmentSuggestionEntity> findByStatus(Status status, Pageable pageable);

    Page<ReplenishmentSuggestionEntity> findByWarehouseIdIgnoreCase(String warehouseId, Pageable pageable);

    Page<ReplenishmentSuggestionEntity> findByWarehouseIdIgnoreCaseAndStatus(
            String warehouseId, Status status, Pageable pageable);
}
