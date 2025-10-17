package com.skishop.platform.point.domain.repository;

import com.skishop.platform.point.domain.model.ExpirationStatus;
import com.skishop.platform.point.domain.model.PointsExpiration;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

@Repository
public interface PointsExpirationRepository extends JpaRepository<PointsExpiration, String> {

    List<PointsExpiration> findByCustomerIdAndStatus(String customerId, ExpirationStatus status);

    @Query("SELECT pe FROM PointsExpiration pe WHERE pe.status = :status AND pe.expiresAt <= :expirationDate")
    List<PointsExpiration> findExpiringPoints(@Param("status") ExpirationStatus status, @Param("expirationDate") OffsetDateTime expirationDate);

    @Query("SELECT pe FROM PointsExpiration pe WHERE pe.status = :status AND pe.expiresAt BETWEEN :startDate AND :endDate")
    List<PointsExpiration> findPointsExpiringBetween(@Param("status") ExpirationStatus status, @Param("startDate") OffsetDateTime startDate, @Param("endDate") OffsetDateTime endDate);
    
    long countByExpirationDateBeforeAndStatusNot(OffsetDateTime expirationDate, ExpirationStatus status);
}
