package com.skishop.platform.cart.config;

import com.skishop.platform.cart.repository.CartRepository;
import com.skishop.platform.cart.repository.OutboxEventRepository;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Custom health indicator for Payment Cart Service.
 * Checks database connectivity, outbox health, and service readiness.
 */
@Component
public class CartServiceHealthIndicator implements HealthIndicator {

    private final CartRepository cartRepository;
    private final OutboxEventRepository outboxEventRepository;

    public CartServiceHealthIndicator(CartRepository cartRepository,
                                     OutboxEventRepository outboxEventRepository) {
        this.cartRepository = cartRepository;
        this.outboxEventRepository = outboxEventRepository;
    }

    @Override
    public Health health() {
        try {
            // Check database connectivity
            long cartCount = cartRepository.count();

            // Check outbox health
            long pendingEvents = outboxEventRepository.findAll().stream()
                    .filter(e -> e.getStatus().toString().equals("PENDING"))
                    .count();

            long failedEvents = outboxEventRepository.findAll().stream()
                    .filter(e -> e.getStatus().toString().equals("FAILED"))
                    .count();

            // Determine health status
            if (failedEvents > 100) {
                return Health.down()
                        .withDetail("carts", cartCount)
                        .withDetail("pendingEvents", pendingEvents)
                        .withDetail("failedEvents", failedEvents)
                        .withDetail("reason", "Too many failed outbox events")
                        .build();
            }

            if (pendingEvents > 1000) {
                return Health.down()
                        .withDetail("carts", cartCount)
                        .withDetail("pendingEvents", pendingEvents)
                        .withDetail("failedEvents", failedEvents)
                        .withDetail("reason", "Outbox backlog too high")
                        .build();
            }

            return Health.up()
                    .withDetail("carts", cartCount)
                    .withDetail("pendingEvents", pendingEvents)
                    .withDetail("failedEvents", failedEvents)
                    .build();

        } catch (Exception e) {
            return Health.down()
                    .withDetail("error", e.getMessage())
                    .build();
        }
    }
}
