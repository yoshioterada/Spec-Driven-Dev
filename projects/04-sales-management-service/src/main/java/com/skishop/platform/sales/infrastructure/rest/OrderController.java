package com.skishop.platform.sales.infrastructure.rest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.sales.application.dto.CreateOrderRequest;
import com.skishop.platform.sales.application.dto.OrderResponse;
import com.skishop.platform.sales.application.service.OrderService;
import com.skishop.platform.sales.domain.model.OrderHistory;
import com.skishop.platform.sales.infrastructure.idempotency.IdempotencyRecord;
import com.skishop.platform.sales.infrastructure.idempotency.IdempotencyService;
import com.skishop.platform.sales.infrastructure.persistence.OrderHistoryRepository;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orders")
@org.springframework.security.access.prepost.PreAuthorize("isAuthenticated()")
public class OrderController {
    
    private final OrderService orderService;
    private final OrderHistoryRepository orderHistoryRepository;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;
    
    public OrderController(OrderService orderService, 
                          OrderHistoryRepository orderHistoryRepository,
                          IdempotencyService idempotencyService,
                          ObjectMapper objectMapper) {
        this.orderService = orderService;
        this.orderHistoryRepository = orderHistoryRepository;
        this.idempotencyService = idempotencyService;
        this.objectMapper = objectMapper;
    }
    
    @PostMapping
    public ResponseEntity<OrderResponse> createOrder(
            @Valid @RequestBody CreateOrderRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        
        String key = idempotencyKey != null ? idempotencyKey : UUID.randomUUID().toString();
        
        try {
            // Serialize request for idempotency checking
            String requestBody = objectMapper.writeValueAsString(request);
            
            // Check idempotency
            Optional<IdempotencyRecord> existingRecord = idempotencyService.checkIdempotency(key, requestBody);
            if (existingRecord.isPresent()) {
                // Return cached response
                OrderResponse cachedResponse = objectMapper.readValue(
                    existingRecord.get().responseSnippet(), 
                    OrderResponse.class
                );
                return ResponseEntity.ok(cachedResponse);
            }
            
            // Process new order
            OrderResponse response = orderService.createOrder(request, key);
            
            // Store idempotency record
            String responseSnippet = objectMapper.writeValueAsString(response);
            idempotencyService.storeIdempotency(key, requestBody, responseSnippet);
            
            return ResponseEntity.status(HttpStatus.CREATED).body(response);
            
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new RuntimeException("Failed to serialize order response", e);
        } catch (com.skishop.platform.sales.infrastructure.rest.exception.IdempotencyConflictException e) {
            throw e; // Re-throw to preserve 409 status
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new RuntimeException("Invalid order request: " + e.getMessage(), e);
        }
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
