package com.skishop.platform.delivery.domain.repository;

import com.skishop.platform.delivery.domain.entity.ShipmentException;
import com.skishop.platform.delivery.domain.enums.ExceptionSeverity;
import com.skishop.platform.delivery.domain.enums.ExceptionType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Repository for shipment exception persistence.
 */
@Repository
public interface ShipmentExceptionRepository extends JpaRepository<ShipmentException, String> {
    
    List<ShipmentException> findByShipmentId(String shipmentId);
    
    List<ShipmentException> findByShipmentIdAndStatus(String shipmentId, String status);
    
    List<ShipmentException> findByExceptionType(ExceptionType exceptionType);
    
    List<ShipmentException> findBySeverity(ExceptionSeverity severity);
    
    List<ShipmentException> findByStatus(String status);
}
