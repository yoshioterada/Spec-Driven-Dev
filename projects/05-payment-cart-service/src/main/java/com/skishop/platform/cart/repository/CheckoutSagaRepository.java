package com.skishop.platform.cart.repository;

import com.skishop.platform.cart.domain.CheckoutSaga;
import com.skishop.platform.cart.domain.SagaStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Repository for CheckoutSaga entities.
 */
@Repository
public interface CheckoutSagaRepository extends JpaRepository<CheckoutSaga, String> {

    /**
     * Find saga by cart ID.
     */
    @Query("SELECT s FROM CheckoutSaga s WHERE s.cartId = :cartId ORDER BY s.createdAt DESC")
    Optional<CheckoutSaga> findByCartId(@Param("cartId") String cartId);

    /**
     * Find saga by checkout token.
     */
    @Query("SELECT s FROM CheckoutSaga s WHERE s.checkoutToken = :checkoutToken")
    Optional<CheckoutSaga> findByCheckoutToken(@Param("checkoutToken") String checkoutToken);

    /**
     * Find active sagas by status.
     */
    @Query("SELECT s FROM CheckoutSaga s WHERE s.status = :status ORDER BY s.createdAt ASC")
    java.util.List<CheckoutSaga> findByStatus(@Param("status") SagaStatus status);
}
