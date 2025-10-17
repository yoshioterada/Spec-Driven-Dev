package com.skishop.platform.delivery.domain.repository;

import com.skishop.platform.delivery.domain.entity.Shipment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Repository for Shipment entities.
 */
@Repository
public interface ShipmentRepository extends JpaRepository<Shipment, String> {

    /**
     * Find a shipment by order ID.
     * 
     * @param orderId the order ID
     * @return optional shipment
     */
    Optional<Shipment> findByOrderId(String orderId);
}
