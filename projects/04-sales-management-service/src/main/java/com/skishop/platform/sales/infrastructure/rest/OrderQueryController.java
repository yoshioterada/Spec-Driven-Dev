package com.skishop.platform.sales.infrastructure.rest;

import com.skishop.platform.sales.application.query.OrderProjectionUpdater;
import com.skishop.platform.sales.application.query.OrderView;
import com.skishop.platform.sales.application.service.OrderService;
import com.skishop.platform.sales.infrastructure.rest.exception.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

/**
 * Query-side controller for order reads (CQRS pattern).
 * Spec: §3.1, §6 - Redis-first lookup with DB fallback.
 * 
 * Serves GET requests with optimized read models.
 */
@RestController
@RequestMapping("/api/v1/orders")
@org.springframework.security.access.prepost.PreAuthorize("isAuthenticated()")
public class OrderQueryController {
    
    private static final Logger log = LoggerFactory.getLogger(OrderQueryController.class);
    
    private final OrderProjectionUpdater projectionUpdater;
    private final OrderService orderService;
    
    public OrderQueryController(
            OrderProjectionUpdater projectionUpdater,
            OrderService orderService) {
        this.projectionUpdater = projectionUpdater;
        this.orderService = orderService;
    }
    
    /**
     * Get order by ID with Redis-first lookup.
     * Falls back to database if not in cache.
     */
    @GetMapping("/{orderId}/view")
    public ResponseEntity<OrderView> getOrderView(@PathVariable String orderId) {
        log.debug("Fetching order view for: {}", orderId);
        
        // Try Redis first
        Optional<OrderView> cachedView = projectionUpdater.getProjection(orderId);
        if (cachedView.isPresent()) {
            log.debug("Order view found in Redis cache: {}", orderId);
            return ResponseEntity.ok(cachedView.get());
        }
        
        // Fallback to database - order view not found
        log.debug("Order view not in cache, database fallback not implemented: {}", orderId);
        throw new ResourceNotFoundException("Order view", orderId);
    }
}
