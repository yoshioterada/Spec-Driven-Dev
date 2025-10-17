package com.skishop.platform.cart.checkout;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.cart.domain.*;
import com.skishop.platform.cart.dto.CheckoutRequest;
import com.skishop.platform.cart.dto.CheckoutResponse;
import com.skishop.platform.cart.event.DomainEventFactory;
import com.skishop.platform.cart.gateway.PaymentAuthorizationRequest;
import com.skishop.platform.cart.gateway.PaymentAuthorizationResponse;
import com.skishop.platform.cart.gateway.PaymentGateway;
import com.skishop.platform.cart.repository.CartRepository;
import com.skishop.platform.cart.repository.CheckoutSagaRepository;
import com.skishop.platform.cart.repository.OutboxEventRepository;
import com.skishop.platform.cart.service.CartNotFoundException;
import io.micrometer.core.annotation.Timed;
import jakarta.transaction.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;

/**
 * Checkout orchestration service.
 * Implements the checkout saga coordinating payment authorization,
 * inventory reservation, and order creation.
 */
@Service
public class CheckoutService {

    private static final Logger logger = LoggerFactory.getLogger(CheckoutService.class);

    private final CartRepository cartRepository;
    private final CheckoutSagaRepository sagaRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final DomainEventFactory domainEventFactory;
    private final PaymentGateway paymentGateway;

    public CheckoutService(CartRepository cartRepository,
                          CheckoutSagaRepository sagaRepository,
                          OutboxEventRepository outboxEventRepository,
                          DomainEventFactory domainEventFactory,
                          PaymentGateway paymentGateway) {
        this.cartRepository = cartRepository;
        this.sagaRepository = sagaRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.domainEventFactory = domainEventFactory;
        this.paymentGateway = paymentGateway;
    }

    /**
     * Initiate checkout process for a cart.
     */
    @Transactional
    @Timed(value = "cart.checkout.initiate", description = "Time to initiate cart checkout", percentiles = {0.5, 0.95, 0.99})
    public CheckoutResponse initiateCheckout(String cartId, CheckoutRequest request, String correlationId) {
        logger.info("Initiating checkout for cart {} with correlation {}", cartId, correlationId);

        // Load cart with pessimistic lock
        Cart cart = cartRepository.findByIdForUpdate(cartId)
                .orElseThrow(() -> new CartNotFoundException("Cart not found: " + cartId));

        // Validate cart can be checked out
        if (cart.getStatus() != CartStatus.ACTIVE) {
            throw new IllegalStateException("Cart cannot be checked out in status: " + cart.getStatus());
        }

        if (cart.getLines().isEmpty()) {
            throw new IllegalStateException("Cannot checkout empty cart");
        }

        // Create checkout saga
        String sagaId = UlidCreator.getUlid().toString();
        String checkoutToken = UlidCreator.getUlid().toString();

        CheckoutSaga saga = new CheckoutSaga(sagaId, cartId, checkoutToken, correlationId);
        saga.setCurrentStep(SagaStep.VALIDATING_CART);
        saga.setStatus(SagaStatus.IN_PROGRESS);

        // Update cart status
        cart.setStatus(CartStatus.CHECKOUT_PENDING);
        cartRepository.save(cart);

        // Save saga
        sagaRepository.save(saga);

        // Execute checkout steps
        try {
            executeCheckoutSteps(saga, cart, request, correlationId);
        } catch (Exception e) {
            logger.error("Checkout failed for cart {}: {}", cartId, e.getMessage(), e);
            saga.fail(e.getMessage());
            sagaRepository.save(saga);

            // Compensate - release cart
            cart.setStatus(CartStatus.ACTIVE);
            cartRepository.save(cart);

            throw new CheckoutException("Checkout failed: " + e.getMessage(), e);
        }

        logger.info("Checkout initiated successfully for cart {} with token {}", cartId, checkoutToken);

        return new CheckoutResponse(
                checkoutToken,
                cartId,
                cart.getPayableTotal(),
                saga.getStatus().toString(),
                "Checkout initiated successfully"
        );
    }

    /**
     * Execute checkout saga steps.
     */
    private void executeCheckoutSteps(CheckoutSaga saga, Cart cart, CheckoutRequest request, String correlationId) {
        // Step 1: Authorize payment (placeholder - will integrate with payment gateway in Phase 3)
        saga.setCurrentStep(SagaStep.AUTHORIZING_PAYMENT);
        String paymentIntentId = authorizePayment(cart, correlationId);
        saga.setPaymentIntentId(paymentIntentId);
        sagaRepository.save(saga);

        // Step 2: Reserve inventory (placeholder - will integrate with inventory service)
        saga.setCurrentStep(SagaStep.RESERVING_INVENTORY);
        String reservationId = reserveInventory(cart, correlationId);
        saga.setInventoryReservationId(reservationId);
        sagaRepository.save(saga);

        // Step 3: Publish checkout event
        saga.setCurrentStep(SagaStep.PUBLISHING_CHECKOUT_EVENT);
        publishCheckoutEvent(cart, saga, correlationId);

        // Step 4: Complete saga
        saga.setCurrentStep(SagaStep.COMPLETED);
        saga.complete();
        cart.setStatus(CartStatus.CHECKED_OUT);
        
        cartRepository.save(cart);
        sagaRepository.save(saga);
    }

    /**
     * Authorize payment using payment gateway.
     * Spec: §1.1, §2.1 - Integrated payment gateway authorization
     */
    @Timed(value = "cart.payment.authorize", description = "Time to authorize payment", percentiles = {0.5, 0.95, 0.99})
    private String authorizePayment(Cart cart, String correlationId) {
        logger.info("Authorizing payment for cart {} via payment gateway", cart.getId());
        
        // Create authorization request
        PaymentAuthorizationRequest authRequest = new PaymentAuthorizationRequest(
            cart.getId(),
            cart.getPayableTotal(),
            "USD",
            "CREDIT_CARD",
            "tok_" + UlidCreator.getUlid().toString(), // Mock token
            correlationId
        );
        
        // Call payment gateway
        PaymentAuthorizationResponse authResponse = paymentGateway.authorize(authRequest);
        
        if (!authResponse.authorized()) {
            logger.error("Payment authorization failed for cart {}: {} - {}",
                cart.getId(), authResponse.errorCode(), authResponse.errorMessage());
            
            // Publish authorization failed event
            OutboxEvent failedEvent = domainEventFactory.createPaymentAuthorizationFailedEvent(
                "pi_failed_" + UlidCreator.getUlid().toString(),
                cart.getId(),
                authResponse.errorMessage(),
                authResponse.errorCode(),
                correlationId
            );
            outboxEventRepository.save(failedEvent);
            
            throw new CheckoutException("Payment authorization failed: " + authResponse.errorMessage());
        }
        
        String paymentIntentId = authResponse.paymentIntentId();
        
        // Create payment intent record in cart
        CartPayment payment = new CartPayment(
            UlidCreator.getUlid().toString(),
            PaymentMethod.CREDIT_CARD,
            cart.getPayableTotal()
        );
        payment.setPaymentIntentId(paymentIntentId);
        payment.setStatus(PaymentStatus.AUTHORIZED);
        payment.setAuthorizedAt(OffsetDateTime.now());
        cart.addPayment(payment);
        
        logger.info("Payment authorized successfully: {}", paymentIntentId);
        return paymentIntentId;
    }

    /**
     * Reserve inventory (placeholder implementation).
     */
    @Timed(value = "cart.inventory.reserve", description = "Time to reserve inventory", percentiles = {0.5, 0.95, 0.99})
    private String reserveInventory(Cart cart, String correlationId) {
        logger.info("Reserving inventory for cart {} (placeholder)", cart.getId());
        // In Phase 2, this will publish event to inventory service
        // For now, just generate a reservation ID
        String reservationId = "res_" + UlidCreator.getUlid().toString();

        // Update cart lines with reservation ID
        for (CartLine line : cart.getLines()) {
            line.setReservationId(reservationId);
        }

        return reservationId;
    }

    /**
     * Publish checkout completed event.
     */
    private void publishCheckoutEvent(Cart cart, CheckoutSaga saga, String correlationId) {
        logger.info("Publishing checkout event for cart {}", cart.getId());

        OutboxEvent event = domainEventFactory.createCartCheckedOutEvent(
                cart,
                saga.getCheckoutToken(),
                saga.getPaymentIntentId(),
                saga.getInventoryReservationId(),
                correlationId
        );

        outboxEventRepository.save(event);
        
        // Also publish payment authorized event
        OffsetDateTime expiresAt = OffsetDateTime.now().plusMinutes(30);
        OutboxEvent paymentEvent = domainEventFactory.createPaymentAuthorizedEvent(
                saga.getPaymentIntentId(),
                cart.getId(),
                cart.getPayableTotal().toString(),
                "USD",
                expiresAt.toString(),
                correlationId
        );
        
        outboxEventRepository.save(paymentEvent);
    }

    /**
     * Get checkout status by token.
     */
    @Transactional
    public CheckoutSaga getCheckoutStatus(String checkoutToken) {
        return sagaRepository.findByCheckoutToken(checkoutToken)
                .orElseThrow(() -> new CartNotFoundException("Checkout not found: " + checkoutToken));
    }
}
