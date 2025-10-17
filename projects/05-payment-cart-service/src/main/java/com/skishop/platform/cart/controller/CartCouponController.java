package com.skishop.platform.cart.controller;

import com.skishop.platform.cart.dto.CartDetailDto;
import com.skishop.platform.cart.service.CartService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * REST controller for coupon operations.
 * Spec: §6.1 - Coupon application and removal endpoints
 */
@RestController
@RequestMapping("/api/v1/carts/{cartId}/coupons")
@Tag(name = "Cart Coupons", description = "Coupon application and removal operations")
public class CartCouponController {
    
    private final CartService cartService;
    
    public CartCouponController(CartService cartService) {
        this.cartService = cartService;
    }
    
    /**
     * Apply a coupon to the cart.
     * Spec: §6.1 - POST /api/v1/carts/{cartId}/coupons
     */
    @PostMapping
    @Operation(summary = "Apply coupon", description = "Applies a coupon code to the cart")
    @org.springframework.security.access.prepost.PreAuthorize("hasAuthority('SCOPE_cart.write')")
    public ResponseEntity<CartDetailDto> applyCoupon(
            @PathVariable String cartId,
            @RequestBody ApplyCouponRequest request) {
        
        CartDetailDto cart = cartService.applyCoupon(cartId, request.couponCode());
        return ResponseEntity.ok(cart);
    }
    
    /**
     * Remove a coupon from the cart.
     * Spec: §6.1 - DELETE /api/v1/carts/{cartId}/coupons/{couponCode}
     */
    @DeleteMapping("/{couponCode}")
    @Operation(summary = "Remove coupon", description = "Removes a coupon from the cart")
    @org.springframework.security.access.prepost.PreAuthorize("hasAuthority('SCOPE_cart.write')")
    public ResponseEntity<Void> removeCoupon(
            @PathVariable String cartId,
            @PathVariable String couponCode) {
        
        cartService.removeCoupon(cartId, couponCode);
        return ResponseEntity.noContent().build();
    }
    
    /**
     * Request DTO for applying coupons.
     */
    public record ApplyCouponRequest(String couponCode) {}
}
