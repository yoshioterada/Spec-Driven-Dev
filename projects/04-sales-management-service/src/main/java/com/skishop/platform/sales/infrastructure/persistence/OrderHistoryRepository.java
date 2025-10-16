package com.skishop.platform.sales.infrastructure.persistence;

import com.skishop.platform.sales.domain.model.OrderHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface OrderHistoryRepository extends JpaRepository<OrderHistory, String> {
    
    List<OrderHistory> findByOrderIdOrderByOccurredAtDesc(String orderId);
}
