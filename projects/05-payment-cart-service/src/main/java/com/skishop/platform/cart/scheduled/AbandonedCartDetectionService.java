package com.skishop.platform.cart.scheduled;

import com.skishop.platform.cart.domain.*;
import com.skishop.platform.cart.event.DomainEventFactory;
import com.skishop.platform.cart.event.EventEnvelopeBuilder;
import com.skishop.platform.cart.repository.CartRepository;
import com.skishop.platform.cart.repository.OutboxEventRepository;
import com.skishop.platform.cart.service.FeatureFlagService;
import jakarta.transaction.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;

/**
 * Abandoned cart detection service with optimized queries.
 * Spec: §5.1, §12 - Optimized queries with pagination and spec-compliant events
 */
@Service
public class AbandonedCartDetectionService {

    private static final Logger logger = LoggerFactory.getLogger(AbandonedCartDetectionService.class);
    private static final int ABANDONMENT_THRESHOLD_HOURS = 24;
    private static final int RECOVERY_EMAIL_DELAY_HOURS = 1;
    private static final int BATCH_SIZE = 100;

    private final CartRepository cartRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final EventEnvelopeBuilder eventEnvelopeBuilder;
    private final FeatureFlagService featureFlagService;

    public AbandonedCartDetectionService(
            CartRepository cartRepository,
            OutboxEventRepository outboxEventRepository,
            EventEnvelopeBuilder eventEnvelopeBuilder,
            FeatureFlagService featureFlagService) {
        this.cartRepository = cartRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.eventEnvelopeBuilder = eventEnvelopeBuilder;
        this.featureFlagService = featureFlagService;
    }

    /**
     * Detect and mark abandoned carts.
     * Spec: §12 - Optimized with status/timestamp filtering and pagination
     */
    @Scheduled(fixedDelay = 3600000, initialDelay = 60000) // 1 hour
    @Transactional
    public void detectAbandonedCarts() {
        if (!featureFlagService.isAbandonedRecoveryEnabled()) {
            logger.debug("Abandoned cart recovery is disabled");
            return;
        }

        OffsetDateTime abandonmentThreshold = OffsetDateTime.now().minusHours(ABANDONMENT_THRESHOLD_HOURS);
        logger.info("Detecting abandoned carts since {}", abandonmentThreshold);

        int abandonedCount = 0;
        int pageNumber = 0;
        Page<Cart> page;

        do {
            Pageable pageable = PageRequest.of(pageNumber, BATCH_SIZE);
            
            // Optimized query: filter by status and timestamp
            page = cartRepository.findByStatusAndUpdatedAtBeforeAndAbandonedAtIsNull(
                CartStatus.ACTIVE,
                abandonmentThreshold,
                pageable
            );

            for (Cart cart : page.getContent()) {
                if (!cart.getLines().isEmpty()) {
                    // Mark as abandoned
                    cart.setAbandonedAt(OffsetDateTime.now());
                    cart.setStatus(CartStatus.ABANDONED);
                    cartRepository.save(cart);

                    // Emit spec-compliant abandoned cart event
                    emitAbandonedCartEvent(cart);

                    abandonedCount++;
                    logger.debug("Marked cart {} as abandoned", cart.getId());
                }
            }

            pageNumber++;
        } while (page.hasNext());

        logger.info("Detected {} abandoned carts", abandonedCount);
    }

    /**
     * Send recovery reminders for abandoned carts.
     * Spec: §12 - Batch processing with pagination
     */
    @Scheduled(fixedDelay = 3600000, initialDelay = 120000) // 1 hour, 2 min initial delay
    @Transactional
    public void sendRecoveryReminders() {
        if (!featureFlagService.isAbandonedRecoveryEnabled()) {
            logger.debug("Abandoned cart recovery is disabled");
            return;
        }

        OffsetDateTime recoveryThreshold = OffsetDateTime.now().minusHours(RECOVERY_EMAIL_DELAY_HOURS);
        logger.info("Sending recovery reminders for carts abandoned before {}", recoveryThreshold);

        int emailCount = 0;
        int pageNumber = 0;
        Page<Cart> page;

        do {
            Pageable pageable = PageRequest.of(pageNumber, BATCH_SIZE);
            
            // Optimized query: filter by status, timestamp, and null recovery email
            page = cartRepository.findByStatusAndAbandonedAtBeforeAndRecoveryEmailSentAtIsNull(
                CartStatus.ABANDONED,
                recoveryThreshold,
                pageable
            );

            for (Cart cart : page.getContent()) {
                // Mark recovery email as sent
                cart.setRecoveryEmailSentAt(OffsetDateTime.now());
                cartRepository.save(cart);

                // Emit spec-compliant recovery reminder event
                emitRecoveryReminderEvent(cart);

                emailCount++;
                logger.debug("Sent recovery reminder for cart {}", cart.getId());
            }

            pageNumber++;
        } while (page.hasNext());

        logger.info("Sent {} recovery reminders", emailCount);
    }

    /**
     * Emit Cart.Cart.Abandoned event (spec-compliant).
     * Spec: §12 - Replace non-spec Cart.Cart.RecoveryEmailRequested with Cart.Cart.Abandoned
     */
    private void emitAbandonedCartEvent(Cart cart) {
        String payload = String.format("""
                {
                  "cartId": "%s",
                  "userId": "%s",
                  "channel": "%s",
                  "itemCount": %d,
                  "cartTotal": %s,
                  "abandonedAt": "%s",
                  "currency": "USD"
                }
                """,
                cart.getId(),
                cart.getUserId(),
                cart.getChannel(),
                cart.getLines().size(),
                cart.getPayableTotal(),
                cart.getAbandonedAt()
        );

        OutboxEvent event = eventEnvelopeBuilder.buildEvent(
                "Cart",
                cart.getId(),
                "Cart.Cart.Abandoned",
                payload,
                null
        );

        outboxEventRepository.save(event);
    }

    /**
     * Emit Cart.Cart.AbandonmentReminder event (spec-compliant).
     * Spec: §12 - Use spec-defined Cart.Cart.AbandonmentReminder instead of RecoveryEmailRequested
     */
    private void emitRecoveryReminderEvent(Cart cart) {
        String payload = String.format("""
                {
                  "cartId": "%s",
                  "userId": "%s",
                  "cartTotal": %s,
                  "itemCount": %d,
                  "recoveryLink": "/cart/recover/%s",
                  "currency": "USD"
                }
                """,
                cart.getId(),
                cart.getUserId(),
                cart.getPayableTotal(),
                cart.getLines().size(),
                cart.getId()
        );

        OutboxEvent event = eventEnvelopeBuilder.buildEvent(
                "Cart",
                cart.getId(),
                "Cart.Cart.AbandonmentReminder",
                payload,
                null
        );

        outboxEventRepository.save(event);
    }
}
