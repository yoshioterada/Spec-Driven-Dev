package com.skishop.platform.cart.repository;

import com.skishop.platform.cart.domain.Cart;
import com.skishop.platform.cart.domain.CartStatus;
import com.skishop.platform.cart.domain.Channel;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Repository for Cart aggregates.
 */
@Repository
public interface CartRepository extends JpaRepository<Cart, String> {

    /**
     * Find cart by ID with pessimistic lock for update.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Cart c WHERE c.id = :id")
    Optional<Cart> findByIdForUpdate(@Param("id") String id);

    /**
     * Find active cart for user and channel.
     */
    @Query("SELECT c FROM Cart c WHERE c.userId = :userId AND c.channel = :channel AND c.status = :status")
    Optional<Cart> findByUserIdAndChannelAndStatus(
            @Param("userId") String userId,
            @Param("channel") Channel channel,
            @Param("status") CartStatus status);

    /**
     * Find all carts by user ID.
     */
    @Query("SELECT c FROM Cart c WHERE c.userId = :userId ORDER BY c.createdAt DESC")
    java.util.List<Cart> findByUserId(@Param("userId") String userId);
}
