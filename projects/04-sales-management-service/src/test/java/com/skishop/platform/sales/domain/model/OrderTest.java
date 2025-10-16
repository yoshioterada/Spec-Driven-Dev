package com.skishop.platform.sales.domain.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class OrderTest {
    
    @Test
    void shouldCreateOrderWithValidParameters() {
        // Given
        String customerId = "01abc123";
        String cartId = "01def456";
        Money grandTotal = Money.of("JPY", new BigDecimal("45800"));
        
        // When
        Order order = new Order(customerId, cartId, grandTotal);
        
        // Then
        assertNotNull(order.getId());
        assertEquals(customerId, order.getCustomerId());
        assertEquals(cartId, order.getCartId());
        assertEquals(OrderStatus.PENDING, order.getStatus());
        assertEquals(grandTotal, order.getGrandTotal());
        assertEquals(Money.zero("JPY"), order.getAuthorizedAmount());
        assertEquals(Money.zero("JPY"), order.getCapturedAmount());
    }
    
    @Test
    void shouldAddOrderLineToOrder() {
        // Given
        Order order = new Order("01abc123", "01def456", Money.of("JPY", new BigDecimal("45800")));
        Money unitPrice = Money.of("JPY", new BigDecimal("45800"));
        OrderLine line = new OrderLine("SKU-001", 1, unitPrice, null);
        
        // When
        order.addLine(line);
        
        // Then
        assertEquals(1, order.getLines().size());
        assertEquals(order, line.getOrder());
    }
    
    @Test
    void shouldUpdateOrderStatus() {
        // Given
        Order order = new Order("01abc123", "01def456", Money.of("JPY", new BigDecimal("45800")));
        
        // When
        order.updateStatus(OrderStatus.PAYMENT_AUTHORIZED);
        
        // Then
        assertEquals(OrderStatus.PAYMENT_AUTHORIZED, order.getStatus());
    }
    
    @Test
    void shouldThrowExceptionWhenCustomerIdIsNull() {
        // When & Then
        assertThrows(NullPointerException.class, () -> {
            new Order(null, "01def456", Money.of("JPY", new BigDecimal("45800")));
        });
    }
}
