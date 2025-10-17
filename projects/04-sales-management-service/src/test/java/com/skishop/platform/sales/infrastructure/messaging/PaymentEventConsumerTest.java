package com.skishop.platform.sales.infrastructure.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.sales.domain.event.PaymentAuthorizedEvent;
import com.skishop.platform.sales.domain.model.*;
import com.skishop.platform.sales.domain.service.OrderDomainService;
import com.skishop.platform.sales.infrastructure.messaging.consumer.PaymentEventConsumer;
import com.skishop.platform.sales.infrastructure.persistence.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentEventConsumerTest {
    
    @Mock
    private OrderRepository orderRepository;
    
    @Mock
    private OrderDomainService orderDomainService;
    
    @Mock
    private com.skishop.platform.sales.infrastructure.metrics.OrderMetrics orderMetrics;
    
    @Mock
    private com.skishop.platform.sales.application.compensation.OrderCompensationService compensationService;
    
    private PaymentEventConsumer paymentEventConsumer;
    private ObjectMapper objectMapper;
    
    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        paymentEventConsumer = new PaymentEventConsumer(orderRepository, orderDomainService, orderMetrics, compensationService, objectMapper);
    }
    
    @Test
    void shouldHandlePaymentAuthorizedEvent() {
        // Given
        Order order = new Order("customer123", "cart456", Money.of("JPY", new BigDecimal("10000")));
        OrderPayment payment = new OrderPayment("intent123", Money.of("JPY", new BigDecimal("10000")));
        order.addPayment(payment);
        
        when(orderRepository.findById(order.getId())).thenReturn(Optional.of(order));
        
        PaymentAuthorizedEvent event = new PaymentAuthorizedEvent(
            "event123",
            "intent123",
            order.getId(),
            "JPY",
            new BigDecimal("10000"),
            ZonedDateTime.now().plusHours(1),
            "corr123",
            "trace123"
        );
        
        // When
        paymentEventConsumer.handlePaymentAuthorized(event);
        
        // Then
        verify(orderDomainService).authorizePayment(any(OrderPayment.class), any(ZonedDateTime.class));
        verify(orderDomainService).transitionOrderStatus(eq(order), eq(OrderStatus.PAYMENT_AUTHORIZED), anyString(), anyString());
        verify(orderRepository).save(order);
    }
    
    @Test
    void shouldHandleOrderNotFound() {
        // Given
        when(orderRepository.findById("nonexistent")).thenReturn(Optional.empty());
        
        PaymentAuthorizedEvent event = new PaymentAuthorizedEvent(
            "event123",
            "intent123",
            "nonexistent",
            "JPY",
            new BigDecimal("10000"),
            ZonedDateTime.now().plusHours(1),
            "corr123",
            "trace123"
        );
        
        // When
        paymentEventConsumer.handlePaymentAuthorized(event);
        
        // Then
        verify(orderDomainService, never()).authorizePayment(any(), any());
        verify(orderRepository, never()).save(any());
    }
}
