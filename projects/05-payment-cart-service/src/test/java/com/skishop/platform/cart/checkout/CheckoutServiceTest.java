package com.skishop.platform.cart.checkout;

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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for CheckoutService.
 */
@ExtendWith(MockitoExtension.class)
class CheckoutServiceTest {

    @Mock
    private CartRepository cartRepository;

    @Mock
    private CheckoutSagaRepository sagaRepository;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private DomainEventFactory domainEventFactory;

    @Mock
    private PaymentGateway paymentGateway;

    @InjectMocks
    private CheckoutService checkoutService;

    private Cart testCart;
    private CheckoutRequest testRequest;

    @BeforeEach
    void setUp() {
        // Setup default domain event factory behavior
        lenient().when(domainEventFactory.createCartCheckedOutEvent(any(), any(), any(), any(), any()))
                .thenReturn(new OutboxEvent("event-id", "Cart", "cart-id", "Cart.Cart.CheckedOut", "{}", null, null));
        
        lenient().when(domainEventFactory.createPaymentAuthorizedEvent(any(), any(), any(), any(), any(), any()))
                .thenReturn(new OutboxEvent("event-id", "Payment", "payment-id", "Payment.Payment.Authorized", "{}", null, null));

        lenient().when(domainEventFactory.createPaymentAuthorizationFailedEvent(any(), any(), any(), any(), any()))
                .thenReturn(new OutboxEvent("event-id", "Payment", "payment-id", "Payment.Payment.AuthorizationFailed", "{}", null, null));

        // Setup default payment gateway behavior
        lenient().when(paymentGateway.authorize(any(PaymentAuthorizationRequest.class)))
                .thenAnswer(invocation -> {
                    PaymentAuthorizationRequest req = invocation.getArgument(0);
                    return PaymentAuthorizationResponse.success(
                        "pi_test_123",
                        req.amount(),
                        req.currency(),
                        java.time.OffsetDateTime.now().plusMinutes(30)
                    );
                });

        // Create test cart with items
        testCart = new Cart("cart-123", "user-123", Channel.WEB);
        testCart.setStatus(CartStatus.ACTIVE);
        testCart.setPayableTotal(new BigDecimal("250.00"));

        CartLine line = new CartLine("line-1", "SKI-001", 2, new BigDecimal("100.00"));
        testCart.addLine(line);

        // Create test checkout request
        testRequest = new CheckoutRequest(
                "123 Main St, Tokyo",
                "123 Main St, Tokyo",
                null
        );
    }

    @Test
    void initiateCheckout_shouldCreateSagaAndProcessCheckout() {
        // Arrange
        String cartId = "cart-123";
        String correlationId = "corr-123";

        when(cartRepository.findByIdForUpdate(cartId)).thenReturn(Optional.of(testCart));
        when(cartRepository.save(any(Cart.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(sagaRepository.save(any(CheckoutSaga.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        CheckoutResponse response = checkoutService.initiateCheckout(cartId, testRequest, correlationId);

        // Assert
        assertThat(response).isNotNull();
        assertThat(response.cartId()).isEqualTo(cartId);
        assertThat(response.checkoutToken()).isNotNull();
        assertThat(response.totalAmount()).isEqualByComparingTo(new BigDecimal("250.00"));
        assertThat(response.status()).isEqualTo("COMPLETED");

        // Verify cart status updated
        ArgumentCaptor<Cart> cartCaptor = ArgumentCaptor.forClass(Cart.class);
        verify(cartRepository, atLeast(1)).save(cartCaptor.capture());
        Cart savedCart = cartCaptor.getValue();
        assertThat(savedCart.getStatus()).isIn(CartStatus.CHECKOUT_PENDING, CartStatus.CHECKED_OUT);

        // Verify saga created
        ArgumentCaptor<CheckoutSaga> sagaCaptor = ArgumentCaptor.forClass(CheckoutSaga.class);
        verify(sagaRepository, atLeast(1)).save(sagaCaptor.capture());
        CheckoutSaga savedSaga = sagaCaptor.getValue();
        assertThat(savedSaga.getCartId()).isEqualTo(cartId);
        assertThat(savedSaga.getCorrelationId()).isEqualTo(correlationId);

        // Verify outbox events created (2: Cart.CheckedOut + Payment.Authorized)
        verify(outboxEventRepository, times(2)).save(any(OutboxEvent.class));
    }

    @Test
    void initiateCheckout_withNonExistentCart_shouldThrowException() {
        // Arrange
        String cartId = "nonexistent-cart";
        String correlationId = "corr-123";

        when(cartRepository.findByIdForUpdate(cartId)).thenReturn(Optional.empty());

        // Act & Assert
        assertThatThrownBy(() -> checkoutService.initiateCheckout(cartId, testRequest, correlationId))
                .isInstanceOf(CartNotFoundException.class)
                .hasMessageContaining("Cart not found");

        verify(sagaRepository, never()).save(any());
        verify(outboxEventRepository, never()).save(any());
    }

    @Test
    void initiateCheckout_withNonActiveCart_shouldThrowException() {
        // Arrange
        String cartId = "cart-123";
        String correlationId = "corr-123";

        testCart.setStatus(CartStatus.CHECKED_OUT);
        when(cartRepository.findByIdForUpdate(cartId)).thenReturn(Optional.of(testCart));

        // Act & Assert
        assertThatThrownBy(() -> checkoutService.initiateCheckout(cartId, testRequest, correlationId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Cart cannot be checked out in status");

        verify(sagaRepository, never()).save(any());
    }

    @Test
    void initiateCheckout_withEmptyCart_shouldThrowException() {
        // Arrange
        String cartId = "cart-123";
        String correlationId = "corr-123";

        testCart.getLines().clear();
        when(cartRepository.findByIdForUpdate(cartId)).thenReturn(Optional.of(testCart));

        // Act & Assert
        assertThatThrownBy(() -> checkoutService.initiateCheckout(cartId, testRequest, correlationId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Cannot checkout empty cart");

        verify(sagaRepository, never()).save(any());
    }

    @Test
    void initiateCheckout_shouldCreatePaymentIntent() {
        // Arrange
        String cartId = "cart-123";
        String correlationId = "corr-123";

        when(cartRepository.findByIdForUpdate(cartId)).thenReturn(Optional.of(testCart));
        when(cartRepository.save(any(Cart.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(sagaRepository.save(any(CheckoutSaga.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        CheckoutResponse response = checkoutService.initiateCheckout(cartId, testRequest, correlationId);

        // Assert
        ArgumentCaptor<CheckoutSaga> sagaCaptor = ArgumentCaptor.forClass(CheckoutSaga.class);
        verify(sagaRepository, atLeast(1)).save(sagaCaptor.capture());

        CheckoutSaga saga = sagaCaptor.getValue();
        assertThat(saga.getPaymentIntentId()).isNotNull();
        assertThat(saga.getPaymentIntentId()).startsWith("pi_");
    }

    @Test
    void initiateCheckout_shouldReserveInventory() {
        // Arrange
        String cartId = "cart-123";
        String correlationId = "corr-123";

        when(cartRepository.findByIdForUpdate(cartId)).thenReturn(Optional.of(testCart));
        when(cartRepository.save(any(Cart.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(sagaRepository.save(any(CheckoutSaga.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        CheckoutResponse response = checkoutService.initiateCheckout(cartId, testRequest, correlationId);

        // Assert
        ArgumentCaptor<CheckoutSaga> sagaCaptor = ArgumentCaptor.forClass(CheckoutSaga.class);
        verify(sagaRepository, atLeast(1)).save(sagaCaptor.capture());

        CheckoutSaga saga = sagaCaptor.getValue();
        assertThat(saga.getInventoryReservationId()).isNotNull();
        assertThat(saga.getInventoryReservationId()).startsWith("res_");

        // Verify cart lines have reservation ID
        ArgumentCaptor<Cart> cartCaptor = ArgumentCaptor.forClass(Cart.class);
        verify(cartRepository, atLeast(1)).save(cartCaptor.capture());
        Cart savedCart = cartCaptor.getValue();
        assertThat(savedCart.getLines()).allMatch(line -> line.getReservationId() != null);
    }

    @Test
    void getCheckoutStatus_shouldReturnSaga() {
        // Arrange
        String checkoutToken = "token-123";
        CheckoutSaga saga = new CheckoutSaga("saga-1", "cart-123", checkoutToken, "corr-123");

        when(sagaRepository.findByCheckoutToken(checkoutToken)).thenReturn(Optional.of(saga));

        // Act
        CheckoutSaga result = checkoutService.getCheckoutStatus(checkoutToken);

        // Assert
        assertThat(result).isNotNull();
        assertThat(result.getCheckoutToken()).isEqualTo(checkoutToken);

        verify(sagaRepository, times(1)).findByCheckoutToken(checkoutToken);
    }

    @Test
    void getCheckoutStatus_withInvalidToken_shouldThrowException() {
        // Arrange
        String checkoutToken = "invalid-token";

        when(sagaRepository.findByCheckoutToken(checkoutToken)).thenReturn(Optional.empty());

        // Act & Assert
        assertThatThrownBy(() -> checkoutService.getCheckoutStatus(checkoutToken))
                .isInstanceOf(CartNotFoundException.class)
                .hasMessageContaining("Checkout not found");
    }
}
