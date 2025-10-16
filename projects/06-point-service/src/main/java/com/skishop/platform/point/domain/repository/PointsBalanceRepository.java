package com.skishop.platform.point.domain.repository;

import com.skishop.platform.point.domain.model.PointsBalance;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PointsBalanceRepository extends JpaRepository<PointsBalance, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT pb FROM PointsBalance pb WHERE pb.customerId = :customerId")
    Optional<PointsBalance> findByCustomerIdForUpdate(@Param("customerId") String customerId);

    Optional<PointsBalance> findByCustomerId(String customerId);
}
