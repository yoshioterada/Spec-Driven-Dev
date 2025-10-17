package com.skishop.platform.delivery.domain.repository;

import com.skishop.platform.delivery.domain.entity.ShipmentEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Repository for ShipmentEvent entities.
 */
@Repository
public interface ShipmentEventRepository extends JpaRepository<ShipmentEvent, String> {

    /**
     * Find events by shipment ID, ordered by occurrence time descending.
     * 
     * @param shipmentId the shipment ID
     * @param pageable pagination information
     * @return page of shipment events
     */
    Page<ShipmentEvent> findByShipmentIdOrderByOccurredAtDesc(String shipmentId, Pageable pageable);
}
