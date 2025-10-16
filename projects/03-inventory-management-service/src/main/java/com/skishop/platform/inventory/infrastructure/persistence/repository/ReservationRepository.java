package com.skishop.platform.inventory.infrastructure.persistence.repository;

import com.skishop.platform.inventory.infrastructure.persistence.entity.ReservationEntity;
import com.skishop.platform.inventory.domain.model.ReservationStatus;
import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReservationRepository extends JpaRepository<ReservationEntity, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ReservationEntity r where r.id = :id")
    Optional<ReservationEntity> findByIdForUpdate(@Param("id") String id);

    List<ReservationEntity> findByOrderIdAndStatusIn(String orderId, List<ReservationStatus> statuses);

    List<ReservationEntity> findByOrderId(String orderId);

    boolean existsByIdempotencyKey(String idempotencyKey);

    @Query(
        value = """
            select *
            from inventory.reservation
            where status in ('PENDING_CONFIRMATION','PARTIALLY_CONFIRMED','PARTIALLY_RELEASED')
              and expires_at <= :cutoff
            order by expires_at asc
            limit :batchSize
            for update skip locked
            """,
        nativeQuery = true)
    List<ReservationEntity> lockExpiredReservations(
        @Param("cutoff") OffsetDateTime cutoff, @Param("batchSize") int batchSize);
}
