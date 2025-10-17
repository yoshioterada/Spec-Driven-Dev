package com.skishop.platform.cart.service;

import com.skishop.platform.cart.domain.*;
import com.skishop.platform.cart.dto.*;
import com.skishop.platform.cart.event.EventEnvelopeBuilder;
import com.skishop.platform.cart.repository.CartRepository;
import com.skishop.platform.cart.repository.OutboxEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
/**
 * Unit tests for CartService.
 */
@ExtendWith(MockitoExtension.class)
class CartServiceTest {

    @Mock
    private CartRepository cartRepository;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private PricingService pricingService;

    @Mock
    private EventEnvelopeBuilder eventEnvelopeBuilder;

    @InjectMocks
    private CartService cartService;

    @BeforeEach
    void setUp() {
        // Setup default pricing service behavior (lenient for tests that don't use it)
        lenient().when(pricingService.calculateTax(any())).thenAnswer(invocation -> {
            BigDecimal subtotal = invocation.getArgument(0);
            return subtotal.multiply(new BigDecimal("0.10"));
        });

        // Setup default event envelope builder behavior
        lenient().when(eventEnvelopeBuilder.buildEvent(any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    String aggregateType = invocation.getArgument(0);
                    String aggregateId = invocation.getArgument(1);
                    String eventType = invocation.getArgument(2);
                    String payload = invocation.getArgument(3);
                    String correlationId = invocation.getArgument(4);
                    return new OutboxEvent("event-id", aggregateType, aggregateId, eventType, payload, correlationId, null);
                });
    }

    @Test
    void createCart_shouldCreateNewCart() {
        // Arrange
        CreateCartRequest request = new CreateCartRequest(Channel.WEB, "user-123");
        Cart savedCart = new Cart("cart-id", "user-123", Channel.WEB);

        when(cartRepository.save(any(Cart.class))).thenReturn(savedCart);

        // Act
        CartSummaryDto result = cartService.createCart(request);

        // Assert
        assertThat(result).isNotNull();
        assertThat(result.userId()).isEqualTo("user-123");
        assertThat(result.channel()).isEqualTo(Channel.WEB);
        assertThat(result.status()).isEqualTo(CartStatus.ACTIVE);

        verify(cartRepository, times(1)).save(any(Cart.class));
        verify(outboxEventRepository, times(1)).save(any(OutboxEvent.class));
    }

    @Test
    void createCart_withoutUserId_shouldGenerateAnonymousId() {
        // Arrange
        CreateCartRequest request = new CreateCartRequest(Channel.MOBILE, null);
        Cart savedCart = new Cart("cart-id", "anonymous-xyz", Channel.MOBILE);

        when(cartRepository.save(any(Cart.class))).thenReturn(savedCart);

        // Act
        CartSummaryDto result = cartService.createCart(request);

        // Assert
        assertThat(result).isNotNull();
        assertThat(result.userId()).startsWith("anonymous-");
        assertThat(result.channel()).isEqualTo(Channel.MOBILE);

        verify(cartRepository, times(1)).save(any(Cart.class));
    }

    @Test
    void addItem_shouldAddNewItemToCart() {
        // Arrange
        String cartId = "cart-123";
        AddItemRequest request = new AddItemRequest("SKI-001", 2, null);

        Cart cart = new Cart(cartId, "user-123", Channel.WEB);
        when(cartRepository.findByIdForUpdate(cartId)).thenReturn(Optional.of(cart));
        when(cartRepository.save(any(Cart.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        CartDetailDto result = cartService.addItem(cartId, request);

        // Assert
        assertThat(result).isNotNull();
        assertThat(result.lines()).hasSize(1);
        assertThat(result.lines().get(0).sku()).isEqualTo("SKI-001");
        assertThat(result.lines().get(0).quantity()).isEqualTo(2);

        verify(cartRepository, times(1)).findByIdForUpdate(cartId);
        verify(cartRepository, times(1)).save(any(Cart.class));
        verify(outboxEventRepository, times(1)).save(any(OutboxEvent.class));
    }

    @Test
    void addItem_withExistingSku_shouldUpdateQuantity() {
        // Arrange
        String cartId = "cart-123";
        AddItemRequest request = new AddItemRequest("SKI-001", 3, null);

        Cart cart = new Cart(cartId, "user-123", Channel.WEB);
        CartLine existingLine = new CartLine("line-1", "SKI-001", 2, BigDecimal.valueOf(100.00));
        cart.addLine(existingLine);

        when(cartRepository.findByIdForUpdate(cartId)).thenReturn(Optional.of(cart));
        when(cartRepository.save(any(Cart.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        CartDetailDto result = cartService.addItem(cartId, request);

        // Assert
        assertThat(result).isNotNull();
        assertThat(result.lines()).hasSize(1);
        assertThat(result.lines().get(0).quantity()).isEqualTo(5); // 2 + 3

        verify(cartRepository, times(1)).findByIdForUpdate(cartId);
        verify(cartRepository, times(1)).save(any(Cart.class));
    }

    @Test
    void addItem_toNonActiveCart_shouldThrowException() {
        // Arrange
        String cartId = "cart-123";
        AddItemRequest request = new AddItemRequest("SKI-001", 2, null);

        Cart cart = new Cart(cartId, "user-123", Channel.WEB);
        cart.setStatus(CartStatus.CHECKED_OUT);

        when(cartRepository.findByIdForUpdate(cartId)).thenReturn(Optional.of(cart));

        // Act & Assert
        assertThatThrownBy(() -> cartService.addItem(cartId, request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Cannot modify cart in status");

        verify(cartRepository, never()).save(any(Cart.class));
    }

    @Test
    void addItem_toNonExistentCart_shouldThrowException() {
        // Arrange
        String cartId = "nonexistent-cart";
        AddItemRequest request = new AddItemRequest("SKI-001", 2, null);

        when(cartRepository.findByIdForUpdate(cartId)).thenReturn(Optional.empty());

        // Act & Assert
        assertThatThrownBy(() -> cartService.addItem(cartId, request))
                .isInstanceOf(CartNotFoundException.class)
                .hasMessageContaining("Cart not found");

        verify(cartRepository, never()).save(any(Cart.class));
    }

    @Test
    void updateQuantity_shouldUpdateItemQuantity() {
        // Arrange
        String cartId = "cart-123";
        String itemId = "line-1";
        UpdateQuantityRequest request = new UpdateQuantityRequest(5);

        Cart cart = new Cart(cartId, "user-123", Channel.WEB);
        CartLine line = new CartLine(itemId, "SKI-001", 2, BigDecimal.valueOf(100.00));
        cart.addLine(line);

        when(cartRepository.findByIdForUpdate(cartId)).thenReturn(Optional.of(cart));
        when(cartRepository.save(any(Cart.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        CartDetailDto result = cartService.updateQuantity(cartId, itemId, request);

        // Assert
        assertThat(result).isNotNull();
        assertThat(result.lines().get(0).quantity()).isEqualTo(5);

        verify(cartRepository, times(1)).findByIdForUpdate(cartId);
        verify(cartRepository, times(1)).save(any(Cart.class));
    }

    @Test
    void removeItem_shouldRemoveItemFromCart() {
        // Arrange
        String cartId = "cart-123";
        String itemId = "line-1";

        Cart cart = new Cart(cartId, "user-123", Channel.WEB);
        CartLine line = new CartLine(itemId, "SKI-001", 2, BigDecimal.valueOf(100.00));
        cart.addLine(line);

        when(cartRepository.findByIdForUpdate(cartId)).thenReturn(Optional.of(cart));
        when(cartRepository.save(any(Cart.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        cartService.removeItem(cartId, itemId);

        // Assert
        ArgumentCaptor<Cart> cartCaptor = ArgumentCaptor.forClass(Cart.class);
        verify(cartRepository).save(cartCaptor.capture());
        assertThat(cartCaptor.getValue().getLines()).isEmpty();
    }

    @Test
    void getCart_shouldReturnCartDetails() {
        // Arrange
        String cartId = "cart-123";
        Cart cart = new Cart(cartId, "user-123", Channel.WEB);
        CartLine line = new CartLine("line-1", "SKI-001", 2, BigDecimal.valueOf(100.00));
        cart.addLine(line);

        when(cartRepository.findById(cartId)).thenReturn(Optional.of(cart));

        // Act
        CartDetailDto result = cartService.getCart(cartId);

        // Assert
        assertThat(result).isNotNull();
        assertThat(result.id()).isEqualTo(cartId);
        assertThat(result.lines()).hasSize(1);

        verify(cartRepository, times(1)).findById(cartId);
    }

    @Test
    void listCarts_shouldReturnUserCarts() {
        // Arrange
        String userId = "user-123";
        Cart cart1 = new Cart("cart-1", userId, Channel.WEB);
        Cart cart2 = new Cart("cart-2", userId, Channel.MOBILE);

        when(cartRepository.findByUserId(userId)).thenReturn(List.of(cart1, cart2));

        // Act
        List<CartSummaryDto> result = cartService.listCarts(userId);

        // Assert
        assertThat(result).hasSize(2);
        assertThat(result).extracting(CartSummaryDto::id).containsExactly("cart-1", "cart-2");

        verify(cartRepository, times(1)).findByUserId(userId);
    }

    @Test
    void addItem_shouldCalculateTotalsCorrectly() {
        // Arrange
        String cartId = "cart-123";
        AddItemRequest request = new AddItemRequest("SKI-001", 2, null);

        Cart cart = new Cart(cartId, "user-123", Channel.WEB);
        when(cartRepository.findByIdForUpdate(cartId)).thenReturn(Optional.of(cart));
        when(cartRepository.save(any(Cart.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        CartDetailDto result = cartService.addItem(cartId, request);

        // Assert - verify totals are calculated
        // merchandiseTotal = 2 * 100 = 200
        // tax = 200 * 0.10 = 20
        // payableTotal = 200 + 20 = 220
        assertThat(result.merchandiseTotal()).isEqualByComparingTo(new BigDecimal("200.00"));
        assertThat(result.taxTotal()).isEqualByComparingTo(new BigDecimal("20.00"));
        assertThat(result.payableTotal()).isEqualByComparingTo(new BigDecimal("220.00"));

        verify(pricingService, times(1)).calculateTax(any());
    }
}
