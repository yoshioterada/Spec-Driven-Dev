package com.skishop.platform.cart.controller;

import com.skishop.platform.cart.checkout.CheckoutService;
import com.skishop.platform.cart.dto.*;
import com.skishop.platform.cart.service.CartService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST controller for cart command operations.
 * Handles cart creation, item management, and checkout initiation.
 */
@RestController
@RequestMapping("/api/v1/carts")
@Tag(name = "Cart Commands", description = "Cart mutation and command operations")
public class CartCommandController {

    private final CartService cartService;
    private final CheckoutService checkoutService;

    public CartCommandController(CartService cartService, CheckoutService checkoutService) {
        this.cartService = cartService;
        this.checkoutService = checkoutService;
    }

    /**
     * Create a new cart.
     */
    @PostMapping
    @Operation(summary = "Create a new cart", description = "Creates a new shopping cart for the specified channel")
    public ResponseEntity<CartSummaryDto> createCart(
            @Valid @RequestBody CreateCartRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {

        CartSummaryDto cart = cartService.createCart(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(cart);
    }

    /**
     * Add an item to the cart.
     */
    @PostMapping("/{cartId}/items")
    @Operation(summary = "Add item to cart", description = "Adds a new item or updates quantity if item exists")
    public ResponseEntity<CartDetailDto> addItem(
            @PathVariable String cartId,
            @Valid @RequestBody AddItemRequest request) {

        CartDetailDto cart = cartService.addItem(cartId, request);
        return ResponseEntity.ok(cart);
    }

    /**
     * Update item quantity.
     */
    @PatchMapping("/{cartId}/items/{itemId}")
    @Operation(summary = "Update item quantity", description = "Updates the quantity of an existing cart item")
    public ResponseEntity<CartDetailDto> updateQuantity(
            @PathVariable String cartId,
            @PathVariable String itemId,
            @Valid @RequestBody UpdateQuantityRequest request) {

        CartDetailDto cart = cartService.updateQuantity(cartId, itemId, request);
        return ResponseEntity.ok(cart);
    }

    /**
     * Remove an item from the cart.
     */
    @DeleteMapping("/{cartId}/items/{itemId}")
    @Operation(summary = "Remove item from cart", description = "Removes an item from the cart")
    public ResponseEntity<Void> removeItem(
            @PathVariable String cartId,
            @PathVariable String itemId) {

        cartService.removeItem(cartId, itemId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Get cart details.
     */
    @GetMapping("/{cartId}")
    @Operation(summary = "Get cart details", description = "Retrieves detailed cart information including line items")
    public ResponseEntity<CartDetailDto> getCart(@PathVariable String cartId) {
        CartDetailDto cart = cartService.getCart(cartId);
        return ResponseEntity.ok(cart);
    }

    /**
     * List carts for a user.
     */
    @GetMapping
    @Operation(summary = "List user carts", description = "Lists all carts for a specific user")
    public ResponseEntity<List<CartSummaryDto>> listCarts(
            @RequestParam String userId) {

        List<CartSummaryDto> carts = cartService.listCarts(userId);
        return ResponseEntity.ok(carts);
    }

    /**
     * Initiate checkout for a cart.
     */
    @PostMapping("/{cartId}/checkout")
    @Operation(summary = "Initiate checkout", description = "Starts the checkout process for a cart")
    public ResponseEntity<CheckoutResponse> checkout(
            @PathVariable String cartId,
            @Valid @RequestBody CheckoutRequest request,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {

        // Generate correlation ID if not provided
        String actualCorrelationId = correlationId != null ? correlationId : UUID.randomUUID().toString();

        CheckoutResponse response = checkoutService.initiateCheckout(cartId, request, actualCorrelationId);
        return ResponseEntity.accepted().body(response);
    }
}
