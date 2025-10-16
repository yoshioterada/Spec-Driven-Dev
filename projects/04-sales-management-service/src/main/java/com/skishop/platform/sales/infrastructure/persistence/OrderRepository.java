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
}
