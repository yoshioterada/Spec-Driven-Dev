package com.skishop.platform.cart.admin;

import com.skishop.platform.cart.domain.Cart;
import com.skishop.platform.cart.domain.CartStatus;
import com.skishop.platform.cart.domain.CheckoutSaga;
import com.skishop.platform.cart.domain.SagaStatus;
import com.skishop.platform.cart.dto.CartDetailDto;
import com.skishop.platform.cart.event.OutboxEventDispatcher;
import com.skishop.platform.cart.repository.CartRepository;
import com.skishop.platform.cart.repository.CheckoutSagaRepository;
import com.skishop.platform.cart.service.CartNotFoundException;
import com.skishop.platform.cart.service.CartService;
import jakarta.transaction.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Admin service for operational tooling.
 * Provides cart recovery, saga replay, and other admin operations.
 */
@Service
public class AdminService {

    private static final Logger logger = LoggerFactory.getLogger(AdminService.class);

    private final CartRepository cartRepository;
    private final CheckoutSagaRepository sagaRepository;
    private final OutboxEventDispatcher outboxEventDispatcher;
    private final CartService cartService;

    public AdminService(CartRepository cartRepository,
                       CheckoutSagaRepository sagaRepository,
                       OutboxEventDispatcher outboxEventDispatcher,
                       CartService cartService) {
        this.cartRepository = cartRepository;
        this.sagaRepository = sagaRepository;
        this.outboxEventDispatcher = outboxEventDispatcher;
        this.cartService = cartService;
    }

    /**
     * Recover an abandoned cart.
     * Reactivates the cart and clears abandonment markers.
     */
    @Transactional
    public CartDetailDto recoverCart(String cartId, String adminReason, String adminUser) {
        logger.info("Admin {} recovering cart {} - reason: {}", adminUser, cartId, adminReason);

        Cart cart = cartRepository.findByIdForUpdate(cartId)
                .orElseThrow(() -> new CartNotFoundException("Cart not found: " + cartId));

        if (cart.getStatus() != CartStatus.ABANDONED) {
            throw new IllegalStateException("Cart is not in ABANDONED status: " + cart.getStatus());
        }

        // Reactivate cart
        cart.setStatus(CartStatus.ACTIVE);
        cart.setAbandonedAt(null);
        cart.setRecoveryEmailSentAt(null);

        cart = cartRepository.save(cart);

        logger.info("Cart {} recovered by admin {}", cartId, adminUser);

        return cartService.getCart(cartId);
    }

    /**
     * Restart a failed checkout saga.
     */
    @Transactional
    public void restartCheckout(String sagaId, String adminReason, String adminUser) {
        logger.info("Admin {} restarting checkout saga {} - reason: {}", adminUser, sagaId, adminReason);

        CheckoutSaga saga = sagaRepository.findById(sagaId)
                .orElseThrow(() -> new IllegalArgumentException("Saga not found: " + sagaId));

        if (saga.getStatus() != SagaStatus.FAILED) {
            throw new IllegalStateException("Saga is not in FAILED status: " + saga.getStatus());
        }

        // Reset saga to allow restart
        saga.setStatus(SagaStatus.STARTED);
        saga.setLastError(null);

        sagaRepository.save(saga);

        logger.info("Checkout saga {} restarted by admin {}", sagaId, adminUser);
    }

    /**
     * Replay failed outbox events.
     */
    @Transactional
    public void replayOutbox(String adminReason, String adminUser) {
        logger.info("Admin {} replaying failed outbox events - reason: {}", adminUser, adminReason);

        outboxEventDispatcher.retryFailedEvents();

        logger.info("Outbox replay completed by admin {}", adminUser);
    }

    /**
     * Get abandoned cart statistics.
     */
    public AbandonedCartStats getAbandonedCartStats() {
        logger.info("Fetching abandoned cart statistics");

        long totalAbandoned = cartRepository.findAll().stream()
                .filter(cart -> cart.getStatus() == CartStatus.ABANDONED)
                .count();

        long recoveryEmailsSent = cartRepository.findAll().stream()
                .filter(cart -> cart.getRecoveryEmailSentAt() != null)
                .count();

        long recovered = cartRepository.findAll().stream()
                .filter(cart -> cart.getStatus() == CartStatus.ACTIVE &&
                        cart.getAbandonedAt() != null)
                .count();

        return new AbandonedCartStats(totalAbandoned, recoveryEmailsSent, recovered);
    }

    /**
     * Abandoned cart statistics record.
     */
    public record AbandonedCartStats(
            long totalAbandoned,
            long recoveryEmailsSent,
            long recovered
    ) {
    }
}
