package com.skishop.platform.cart.event.listener;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.cart.domain.Cart;
import com.skishop.platform.cart.domain.CartStatus;
import com.skishop.platform.cart.event.inbound.InventoryReservationExpiredEvent;
import com.skishop.platform.cart.repository.CartRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Listener for Inventory.Stock.ReservationExpired events.
 * Spec: §2.3.1 - Notifies user session, removes pending checkout lock, recalculates availability
 * 
 * In production, this would be annotated with @ServiceBusListener
 */
@Component
public class InventoryReservationExpiredListener {
    
    private static final Logger log = LoggerFactory.getLogger(InventoryReservationExpiredListener.class);
    
    private final CartRepository cartRepository;
    private final ObjectMapper objectMapper;
    
    public InventoryReservationExpiredListener(
            CartRepository cartRepository,
            ObjectMapper objectMapper) {
        this.cartRepository = cartRepository;
        this.objectMapper = objectMapper;
    }
    
    /**
     * Handle Inventory.Stock.ReservationExpired event.
     * Releases checkout lock and updates cart status.
     * 
     * @ServiceBusListener annotation would be added in production:
     * @ServiceBusListener(destination = "inventory.stock.v1", containerFactory = "serviceBusContainerFactory")
     */
    @Transactional
    public void handleReservationExpired(String messageBody) {
        try {
            InventoryReservationExpiredEvent event = objectMapper.readValue(
                messageBody, InventoryReservationExpiredEvent.class);
            
            log.info("Processing Inventory.Stock.ReservationExpired for cart: {}, reservation: {}",
                event.cartId(), event.reservationId());
            
            Optional<Cart> cartOpt = cartRepository.findById(event.cartId());
            if (cartOpt.isEmpty()) {
                log.warn("Cart not found for reservation expired event: {}", event.cartId());
                return;
            }
            
            Cart cart = cartOpt.get();
            
            // If cart is in checkout pending, revert to active
            if (cart.getStatus() == CartStatus.CHECKOUT_PENDING) {
                cart.setStatus(CartStatus.ACTIVE);
                cartRepository.save(cart);
                log.info("Released checkout lock for cart: {} due to reservation expiration", event.cartId());
            }
            
            // Clear reservation IDs from lines
            cart.getLines().forEach(line -> {
                if (event.reservationId().equals(line.getReservationId())) {
                    line.setReservationId(null);
                }
            });
            cartRepository.save(cart);
            
        } catch (Exception e) {
            log.error("Failed to process reservation expired event", e);
            throw new RuntimeException("Event processing failed", e);
        }
    }
}
