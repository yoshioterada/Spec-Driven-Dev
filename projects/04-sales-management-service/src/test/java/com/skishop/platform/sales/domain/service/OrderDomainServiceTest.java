package com.skishop.platform.sales.domain.service;

import com.skishop.platform.sales.domain.model.*;
import com.skishop.platform.sales.infrastructure.persistence.OrderHistoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OrderDomainServiceTest {
    
    @Mock
    private OrderHistoryRepository orderHistoryRepository;
    
    private OrderDomainService orderDomainService;
    
    @BeforeEach
    void setUp() {
        orderDomainService = new OrderDomainService(orderHistoryRepository);
    }
    
    @Test
    void shouldTransitionOrderStatus() {
        // Given
        Order order = new Order("customer123", "cart456", Money.of("JPY", new BigDecimal("10000")));
        
        // When
        orderDomainService.transitionOrderStatus(order, OrderStatus.PAYMENT_PENDING, "system", "Awaiting payment");
        
        // Then
        assertEquals(OrderStatus.PAYMENT_PENDING, order.getStatus());
        verify(orderHistoryRepository).save(any(OrderHistory.class));
    }
    
    @Test
    void shouldNotTransitionFromTerminalStatus() {
        // Given
        Order order = new Order("customer123", "cart456", Money.of("JPY", new BigDecimal("10000")));
        order.updateStatus(OrderStatus.COMPLETED);
        
        // When & Then
        assertThrows(IllegalStateException.class, () -> {
            orderDomainService.transitionOrderStatus(order, OrderStatus.CANCELED, "system", "Test");
        });
    }
    
    @Test
    void shouldAuthorizePayment() {
        // Given
        Order order = new Order("customer123", "cart456", Money.of("JPY", new BigDecimal("10000")));
        OrderPayment payment = new OrderPayment("intent123", Money.of("JPY", new BigDecimal("10000")));
        order.addPayment(payment);
        ZonedDateTime now = ZonedDateTime.now();
        
        // When
        orderDomainService.authorizePayment(payment, now);
        
        // Then
        assertEquals(PaymentStatus.AUTHORIZED, payment.getStatus());
        assertEquals(now, payment.getAuthorizedAt());
        verify(orderHistoryRepository).save(any(OrderHistory.class));
    }
    
    @Test
    void shouldUpdateLineStatus() {
        // Given
        Order order = new Order("customer123", "cart456", Money.of("JPY", new BigDecimal("10000")));
        OrderLine line = new OrderLine("SKU-001", 1, Money.of("JPY", new BigDecimal("10000")), null);
        order.addLine(line);
        
        // When
        orderDomainService.updateLineStatus(order, line, OrderLineStatus.RESERVED, "Inventory reserved");
        
        // Then
        assertEquals(OrderLineStatus.RESERVED, line.getStatus());
        verify(orderHistoryRepository).save(any(OrderHistory.class));
    }
}
