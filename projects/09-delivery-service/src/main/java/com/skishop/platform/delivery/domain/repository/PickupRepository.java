package com.skishop.platform.delivery.domain.repository;

import com.skishop.platform.delivery.domain.entity.Pickup;
import com.skishop.platform.delivery.domain.enums.PickupStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Repository for Pickup entity.
 */
@Repository
public interface PickupRepository extends JpaRepository<Pickup, String> {

    /**
     * Find pickup by shipment ID.
     */
    Optional<Pickup> findByShipmentId(String shipmentId);

    /**
     * Find pickup by QR code.
     */
    Optional<Pickup> findByQrCode(String qrCode);

    /**
     * Find pickups by location and status.
     */
    List<Pickup> findByLocationIdAndStatus(String locationId, PickupStatus status);
}
