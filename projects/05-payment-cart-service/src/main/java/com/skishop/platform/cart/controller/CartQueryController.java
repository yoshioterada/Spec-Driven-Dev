package com.skishop.platform.cart.controller;

import com.skishop.platform.cart.dto.CartDetailDto;
import com.skishop.platform.cart.dto.CartSummaryDto;
import com.skishop.platform.cart.projection.CartProjectionService;
import com.skishop.platform.cart.service.CartNotFoundException;
import com.skishop.platform.cart.service.CartService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST controller for cart query operations (CQRS read side).
 * Uses cache-first retrieval from Redis with Postgres fallback.
 * Spec: §1.2, §5 - CQRS projections and query API
 */
@RestController
@RequestMapping("/api/v1/carts")
@Tag(name = "Cart Queries", description = "Cart query and read operations (CQRS read side)")
public class CartQueryController {
    
    private final CartProjectionService projectionService;
    private final CartService cartService;
    
    public CartQueryController(
            CartProjectionService projectionService,
            CartService cartService) {
        this.projectionService = projectionService;
        this.cartService = cartService;
    }
    
    /**
     * Get cart details with cache-first retrieval.
     * Checks Redis cache first, falls back to Postgres if not found.
     */
    @GetMapping("/{cartId}")
    @Operation(
        summary = "Get cart details", 
        description = "Retrieves detailed cart information with cache-first strategy")
    public ResponseEntity<CartDetailDto> getCart(@PathVariable String cartId) {
        CartDetailDto cart = projectionService.getCartView(cartId)
            .orElseThrow(() -> new CartNotFoundException("Cart not found: " + cartId));
        return ResponseEntity.ok(cart);
    }
    
    /**
     * List carts for a user.
     * This operation queries the database directly as it requires filtering.
     */
    @GetMapping
    @Operation(summary = "List user carts", description = "Lists all carts for a specific user")
    public ResponseEntity<List<CartSummaryDto>> listCarts(
            @RequestParam String userId) {
        List<CartSummaryDto> carts = cartService.listCarts(userId);
        return ResponseEntity.ok(carts);
    }
}
