package com.skishop.platform.sales.infrastructure.rest;

import com.skishop.platform.sales.application.dto.CreateOrderRequest;
import com.skishop.platform.sales.application.dto.OrderResponse;
import com.skishop.platform.sales.application.service.OrderService;
import com.skishop.platform.sales.domain.model.OrderHistory;
import com.skishop.platform.sales.infrastructure.persistence.OrderHistoryRepository;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {
    
    private final OrderService orderService;
    private final OrderHistoryRepository orderHistoryRepository;
    
    public OrderController(OrderService orderService, OrderHistoryRepository orderHistoryRepository) {
        this.orderService = orderService;
        this.orderHistoryRepository = orderHistoryRepository;
    }
    
    @PostMapping
    public ResponseEntity<OrderResponse> createOrder(
            @Valid @RequestBody CreateOrderRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        
        String key = idempotencyKey != null ? idempotencyKey : java.util.UUID.randomUUID().toString();
        OrderResponse response = orderService.createOrder(request, key);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
    
    @GetMapping("/{orderId}")
    public ResponseEntity<OrderResponse> getOrder(@PathVariable String orderId) {
        return orderService.getOrder(orderId)
            .map(ResponseEntity::ok)
            .orElse(ResponseEntity.notFound().build());
    }
    
    @GetMapping("/{orderId}/timeline")
    public ResponseEntity<List<OrderHistory>> getOrderTimeline(@PathVariable String orderId) {
        List<OrderHistory> history = orderHistoryRepository.findByOrderIdOrderByOccurredAtDesc(orderId);
        return ResponseEntity.ok(history);
    }
}
