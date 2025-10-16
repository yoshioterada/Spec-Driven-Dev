package com.skishop.platform.sales.infrastructure.persistence;

import com.skishop.platform.sales.domain.model.OutboxEvent;
import com.skishop.platform.sales.domain.model.OutboxStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, String> {
    
    List<OutboxEvent> findByStatusOrderByOccurredAtAsc(OutboxStatus status);
}
