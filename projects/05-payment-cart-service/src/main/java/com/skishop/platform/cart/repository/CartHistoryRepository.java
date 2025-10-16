package com.skishop.platform.cart.repository;

import com.skishop.platform.cart.domain.CartHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Repository for CartHistory entities.
 * Provides access to cart audit trail.
 */
@Repository
public interface CartHistoryRepository extends JpaRepository<CartHistory, String> {

    /**
     * Find all history records for a specific cart.
     *
     * @param cartId the cart ID
     * @return list of history records ordered by occurrence time
     */
    List<CartHistory> findByCartIdOrderByOccurredAtDesc(String cartId);

    /**
     * Find history records by actor (for admin/compliance queries).
     *
     * @param actor the actor (user ID or system)
     * @return list of history records
     */
    List<CartHistory> findByActorOrderByOccurredAtDesc(String actor);

    /**
     * Find history records within a time range.
     *
     * @param start start time
     * @param end   end time
     * @return list of history records
     */
    List<CartHistory> findByOccurredAtBetweenOrderByOccurredAtDesc(OffsetDateTime start, OffsetDateTime end);
}
