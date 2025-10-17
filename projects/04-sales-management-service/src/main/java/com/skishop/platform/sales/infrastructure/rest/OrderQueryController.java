package com.skishop.platform.sales.infrastructure.rest;

import com.skishop.platform.sales.application.query.OrderProjectionUpdater;
import com.skishop.platform.sales.application.query.OrderView;
import com.skishop.platform.sales.application.service.OrderService;
import com.skishop.platform.sales.domain.model.Order;
import com.skishop.platform.sales.infrastructure.persistence.OrderRepository;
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
    private final OrderRepository orderRepository;
    
    public OrderQueryController(
            OrderProjectionUpdater projectionUpdater,
            OrderRepository orderRepository) {
        this.projectionUpdater = projectionUpdater;
        this.orderRepository = orderRepository;
    }
    
    /**
     * Get order by ID with Redis-first lookup.
     * Falls back to database if not in cache (Spec §1.2, §3.1).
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
        
        // Fallback to database and rebuild projection (Spec §1.2, §3.1)
        log.debug("Order view not in cache, falling back to database: {}", orderId);
        Optional<Order> orderOpt = orderRepository.findById(orderId);
        
        if (orderOpt.isEmpty()) {
            throw new ResourceNotFoundException("Order", orderId);
        }
        
        Order order = orderOpt.get();
        // Rebuild projection from order aggregate
        projectionUpdater.updateProjection(order);
        
        // Fetch the newly created projection
        Optional<OrderView> rebuiltView = projectionUpdater.getProjection(orderId);
        if (rebuiltView.isEmpty()) {
            log.error("Failed to rebuild projection for order: {}", orderId);
            throw new ResourceNotFoundException("Order view", orderId);
        }
        
        return ResponseEntity.ok(rebuiltView.get());
    }
}
