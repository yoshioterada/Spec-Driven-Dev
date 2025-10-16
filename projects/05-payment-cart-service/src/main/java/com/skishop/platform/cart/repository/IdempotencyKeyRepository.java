package com.skishop.platform.cart.repository;

import com.skishop.platform.cart.domain.IdempotencyKey;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * Repository for IdempotencyKey entities.
 * Provides idempotency enforcement for cart operations.
 */
@Repository
public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, String> {

    /**
     * Find an idempotency key record by the key value.
     *
     * @param idempotencyKey the idempotency key
     * @return optional idempotency key record
     */
    Optional<IdempotencyKey> findByIdempotencyKey(String idempotencyKey);

    /**
     * Delete expired idempotency keys (cleanup job).
     *
     * @param now current time
     * @return number of deleted records
     */
    @Modifying
    @Query("DELETE FROM IdempotencyKey ik WHERE ik.expiresAt < :now")
    int deleteExpiredKeys(OffsetDateTime now);
}
