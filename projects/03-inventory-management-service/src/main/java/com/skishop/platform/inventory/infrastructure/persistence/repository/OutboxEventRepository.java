package com.skishop.platform.inventory.infrastructure.persistence.repository;

import com.skishop.platform.inventory.infrastructure.persistence.entity.OutboxEventEntity;
import com.skishop.platform.inventory.infrastructure.persistence.entity.OutboxEventEntity.Status;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, String> {

    List<OutboxEventEntity> findTop20ByStatusAndAvailableAtLessThanEqualOrderByCreatedAtAsc(Status status, OffsetDateTime availableAt);
}
