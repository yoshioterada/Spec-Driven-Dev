package com.skishop.platform.point.domain.repository;

import com.skishop.platform.point.domain.model.PointsReservation;
import com.skishop.platform.point.domain.model.ReservationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface PointsReservationRepository extends JpaRepository<PointsReservation, String> {

    List<PointsReservation> findByCustomerIdAndStatus(String customerId, ReservationStatus status);

    Optional<PointsReservation> findByIdAndStatus(String id, ReservationStatus status);

    @Query("SELECT pr FROM PointsReservation pr WHERE pr.status = :status AND pr.expiresAt < :now")
    List<PointsReservation> findExpiringReservations(@Param("status") ReservationStatus status, @Param("now") OffsetDateTime now);
    
    long countByStatus(ReservationStatus status);
}
