package com.skishop.platform.cart.repository;

import com.skishop.platform.cart.domain.Cart;
import com.skishop.platform.cart.domain.CartStatus;
import com.skishop.platform.cart.domain.Channel;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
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

    /**
     * Find carts by status and updated timestamp for abandoned cart detection.
     * Spec: §12 - Optimized query with status/timestamp filtering
     */
    @Query("SELECT c FROM Cart c WHERE c.status = :status AND c.updatedAt < :updatedBefore AND c.abandonedAt IS NULL")
    Page<Cart> findByStatusAndUpdatedAtBeforeAndAbandonedAtIsNull(
            @Param("status") CartStatus status,
            @Param("updatedBefore") OffsetDateTime updatedBefore,
            Pageable pageable);

    /**
     * Find abandoned carts for recovery reminder.
     * Spec: §12 - Optimized query with pagination
     */
    @Query("SELECT c FROM Cart c WHERE c.status = :status AND c.abandonedAt < :abandonedBefore AND c.recoveryEmailSentAt IS NULL")
    Page<Cart> findByStatusAndAbandonedAtBeforeAndRecoveryEmailSentAtIsNull(
            @Param("status") CartStatus status,
            @Param("abandonedBefore") OffsetDateTime abandonedBefore,
            Pageable pageable);

    /**
     * Find carts that contain a specific coupon code.
     */
    @Query("SELECT DISTINCT c FROM Cart c JOIN c.coupons co WHERE co.couponCode = :couponCode")
    java.util.List<Cart> findByCouponCode(@Param("couponCode") String couponCode);
}
