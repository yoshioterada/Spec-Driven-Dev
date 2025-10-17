package com.skishop.platform.sales.infrastructure.persistence;

import com.skishop.platform.sales.domain.model.Order;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface OrderRepository extends JpaRepository<Order, String> {
    
    Optional<Order> findByCartId(String cartId);
    
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Order o WHERE o.id = :id")
    Optional<Order> findByIdForUpdate(String id);
    
    Page<Order> findByCustomerId(String customerId, Pageable pageable);
    
    Page<Order> findByStatus(String status, Pageable pageable);
    
    Page<Order> findByCustomerIdAndStatus(String customerId, String status, Pageable pageable);
    
    /**
     * Find order by payment intent ID to avoid full table scans.
     * Requires database index on payments.payment_intent_id for performance.
     */
    @Query("SELECT DISTINCT o FROM Order o JOIN o.payments p WHERE p.paymentIntentId = :paymentIntentId")
    Optional<Order> findByPayments_PaymentIntentId(String paymentIntentId);
    
    /**
     * Find order by reservation ID to avoid full table scans.
     * Requires database index on order_lines.reservation_id for performance.
     */
    @Query("SELECT DISTINCT o FROM Order o JOIN o.lines l WHERE l.reservationId = :reservationId")
    Optional<Order> findByLines_ReservationId(String reservationId);
}
