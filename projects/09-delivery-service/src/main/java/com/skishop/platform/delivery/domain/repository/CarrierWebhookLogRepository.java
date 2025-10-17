package com.skishop.platform.delivery.domain.repository;

import com.skishop.platform.delivery.domain.entity.CarrierWebhookLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface CarrierWebhookLogRepository extends JpaRepository<CarrierWebhookLog, String> {
    
    List<CarrierWebhookLog> findByShipmentIdOrderByReceivedAtDesc(String shipmentId);
    
    List<CarrierWebhookLog> findByCarrierNameAndProcessingStatus(String carrierName, String processingStatus);
    
    List<CarrierWebhookLog> findByReceivedAtBefore(LocalDateTime before);
}
