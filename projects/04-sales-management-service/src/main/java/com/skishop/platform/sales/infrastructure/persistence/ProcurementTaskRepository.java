package com.skishop.platform.sales.infrastructure.persistence;

import com.skishop.platform.sales.domain.model.ProcurementStatus;
import com.skishop.platform.sales.domain.model.ProcurementTask;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ProcurementTaskRepository extends JpaRepository<ProcurementTask, String> {
    
    List<ProcurementTask> findByOrderId(String orderId);
    
    List<ProcurementTask> findByStatusOrderByCreatedAtAsc(ProcurementStatus status);
}
