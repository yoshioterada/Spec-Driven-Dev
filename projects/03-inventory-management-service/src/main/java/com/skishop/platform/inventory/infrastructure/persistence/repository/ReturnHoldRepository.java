package com.skishop.platform.inventory.infrastructure.persistence.repository;

import com.skishop.platform.inventory.infrastructure.persistence.entity.ReturnHoldEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReturnHoldRepository extends JpaRepository<ReturnHoldEntity, String> {

    Optional<ReturnHoldEntity> findByRmaIdAndReservationId(String rmaId, String reservationId);
}
