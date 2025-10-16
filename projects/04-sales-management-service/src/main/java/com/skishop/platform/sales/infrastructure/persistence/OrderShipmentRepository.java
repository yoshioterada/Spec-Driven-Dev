package com.skishop.platform.sales.infrastructure.persistence;

import com.skishop.platform.sales.domain.model.OrderShipment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface OrderShipmentRepository extends JpaRepository<OrderShipment, String> {
    
    List<OrderShipment> findByOrderId(String orderId);
    
    Optional<OrderShipment> findByShipmentId(String shipmentId);
}
