package com.skishop.platform.cart.scheduled;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.cart.domain.*;
import com.skishop.platform.cart.repository.CartRepository;
import com.skishop.platform.cart.repository.OutboxEventRepository;
import jakarta.transaction.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Abandoned cart detection service.
 * Identifies carts that have been inactive for a threshold period and marks them as abandoned.
 */
@Service
public class AbandonedCartDetectionService {

    private static final Logger logger = LoggerFactory.getLogger(AbandonedCartDetectionService.class);
    private static final int ABANDONMENT_THRESHOLD_HOURS = 24;
    private static final int RECOVERY_EMAIL_DELAY_HOURS = 1;

    private final CartRepository cartRepository;
    private final OutboxEventRepository outboxEventRepository;

    public AbandonedCartDetectionService(CartRepository cartRepository,
                                         OutboxEventRepository outboxEventRepository) {
        this.cartRepository = cartRepository;
        this.outboxEventRepository = outboxEventRepository;
    }

    /**
     * Detect and mark abandoned carts.
     * Runs every hour.
     */
    @Scheduled(fixedDelay = 3600000, initialDelay = 60000) // 1 hour
    @Transactional
    public void detectAbandonedCarts() {
        OffsetDateTime abandonmentThreshold = OffsetDateTime.now().minusHours(ABANDONMENT_THRESHOLD_HOURS);

        logger.info("Detecting abandoned carts since {}", abandonmentThreshold);

        // Find active carts that haven't been updated in ABANDONMENT_THRESHOLD_HOURS
        List<Cart> carts = cartRepository.findAll();
        int abandonedCount = 0;

        for (Cart cart : carts) {
            if (cart.getStatus() == CartStatus.ACTIVE &&
                    cart.getUpdatedAt().isBefore(abandonmentThreshold) &&
                    cart.getAbandonedAt() == null &&
                    !cart.getLines().isEmpty()) {

                // Mark as abandoned
                cart.setAbandonedAt(OffsetDateTime.now());
                cart.setStatus(CartStatus.ABANDONED);
                cartRepository.save(cart);

                // Emit abandoned cart event
                emitAbandonedCartEvent(cart);

                abandonedCount++;
                logger.info("Marked cart {} as abandoned", cart.getId());
            }
        }

        logger.info("Detected {} abandoned carts", abandonedCount);
    }

    /**
     * Send recovery emails for abandoned carts.
     * Runs every hour.
     */
    @Scheduled(fixedDelay = 3600000, initialDelay = 120000) // 1 hour, 2 min initial delay
    @Transactional
    public void sendRecoveryEmails() {
        OffsetDateTime recoveryThreshold = OffsetDateTime.now().minusHours(RECOVERY_EMAIL_DELAY_HOURS);

        logger.info("Sending recovery emails for carts abandoned before {}", recoveryThreshold);

        List<Cart> carts = cartRepository.findAll();
        int emailCount = 0;

        for (Cart cart : carts) {
            if (cart.getStatus() == CartStatus.ABANDONED &&
                    cart.getAbandonedAt() != null &&
                    cart.getAbandonedAt().isBefore(recoveryThreshold) &&
                    cart.getRecoveryEmailSentAt() == null) {

                // Mark recovery email as sent
                cart.setRecoveryEmailSentAt(OffsetDateTime.now());
                cartRepository.save(cart);

                // Emit recovery email event
                emitRecoveryEmailEvent(cart);

                emailCount++;
                logger.info("Sent recovery email for cart {}", cart.getId());
            }
        }

        logger.info("Sent {} recovery emails", emailCount);
    }

    /**
     * Emit abandoned cart event.
     */
    private void emitAbandonedCartEvent(Cart cart) {
        String eventId = UlidCreator.getUlid().toString();
        String payload = String.format("""
                {
                  "cartId": "%s",
                  "userId": "%s",
                  "channel": "%s",
                  "itemCount": %d,
                  "cartTotal": %s,
                  "abandonedAt": "%s"
                }
                """,
                cart.getId(),
                cart.getUserId(),
                cart.getChannel(),
                cart.getLines().size(),
                cart.getPayableTotal(),
                cart.getAbandonedAt()
        );

        OutboxEvent event = new OutboxEvent(
                eventId,
                "Cart",
                cart.getId(),
                "Cart.Cart.Abandoned",
                payload,
                null,
                null
        );

        outboxEventRepository.save(event);
    }

    /**
     * Emit recovery email event.
     */
    private void emitRecoveryEmailEvent(Cart cart) {
        String eventId = UlidCreator.getUlid().toString();
        String payload = String.format("""
                {
                  "cartId": "%s",
                  "userId": "%s",
                  "email": "user@example.com",
                  "cartTotal": %s,
                  "itemCount": %d,
                  "recoveryLink": "/cart/recover/%s"
                }
                """,
                cart.getId(),
                cart.getUserId(),
                cart.getPayableTotal(),
                cart.getLines().size(),
                cart.getId()
        );

        OutboxEvent event = new OutboxEvent(
                eventId,
                "Cart",
                cart.getId(),
                "Cart.Cart.RecoveryEmailRequested",
                payload,
                null,
                null
        );

        outboxEventRepository.save(event);
    }
}
