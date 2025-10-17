package com.skishop.platform.point.domain.repository;

import com.skishop.platform.point.domain.model.OutboxEvent;
import com.skishop.platform.point.domain.model.OutboxStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, String> {

    List<OutboxEvent> findByStatusOrderByCreatedAtAsc(OutboxStatus status);
    
    long countByStatus(OutboxStatus status);
}
