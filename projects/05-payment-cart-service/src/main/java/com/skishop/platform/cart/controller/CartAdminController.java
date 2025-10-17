package com.skishop.platform.cart.controller;

import com.skishop.platform.cart.projection.CartProjectionService;
import com.skishop.platform.cart.repository.CartRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * REST controller for administrative operations.
 * Spec: §6.4 - Administrative & Operations API
 */
@RestController
@Tag(name = "Admin", description = "Administrative and operations endpoints")
public class CartAdminController {
    
    private static final Logger log = LoggerFactory.getLogger(CartAdminController.class);
    
    private final CartRepository cartRepository;
    private final CartProjectionService projectionService;
    
    public CartAdminController(
            CartRepository cartRepository,
            CartProjectionService projectionService) {
        this.cartRepository = cartRepository;
        this.projectionService = projectionService;
    }
    
    /**
     * Force cart expiration.
     * Spec: §6.4 - POST /api/v1/carts/{cartId}/force-expire
     */
    @PostMapping("/api/v1/carts/{cartId}/force-expire")
    @Operation(summary = "Force cart expiration", description = "Administratively expires a cart")
    @org.springframework.security.access.prepost.PreAuthorize("hasAuthority('SCOPE_cart.admin')")
    public ResponseEntity<ExpireCartResponse> forceExpire(
            @PathVariable String cartId,
            @RequestBody ExpireCartRequest request) {
        
        log.info("Force expiring cart: {} with reason: {}", cartId, request.reason());
        
        cartRepository.findById(cartId).ifPresent(cart -> {
            cart.setStatus(com.skishop.platform.cart.domain.CartStatus.EXPIRED);
            cartRepository.save(cart);
            projectionService.invalidateCartView(cartId);
        });
        
        return ResponseEntity.accepted().body(
            new ExpireCartResponse(cartId, "EXPIRED", request.reason())
        );
    }
    
    /**
     * Resend checkout event.
     * Spec: §6.4 - POST /api/v1/carts/{cartId}/resend-checkout
     */
    @PostMapping("/api/v1/carts/{cartId}/resend-checkout")
    @Operation(summary = "Resend checkout event", description = "Re-emits the checkout event for a cart")
    public ResponseEntity<ResendEventResponse> resendCheckoutEvent(
            @PathVariable String cartId) {
        
        log.info("Resending checkout event for cart: {}", cartId);
        
        // In production, this would retrieve saga state and re-emit the event
        return ResponseEntity.accepted().body(
            new ResendEventResponse(cartId, "RESENT", "Cart.Cart.CheckedOut")
        );
    }
    
    /**
     * Rebuild cart projection.
     * Spec: §6.4 - POST /admin/v1/carts/rebuild-projection
     */
    @PostMapping("/admin/v1/carts/rebuild-projection")
    @Operation(summary = "Rebuild projection", description = "Rebuilds the cart projection from source")
    @org.springframework.security.access.prepost.PreAuthorize("hasAuthority('SCOPE_cart.admin')")
    public ResponseEntity<RebuildProjectionResponse> rebuildProjection(
            @RequestBody RebuildProjectionRequest request) {
        
        log.info("Rebuilding projection for cart: {}", request.cartId());
        
        projectionService.refreshCartView(request.cartId());
        
        return ResponseEntity.accepted().body(
            new RebuildProjectionResponse(request.cartId(), "REBUILT")
        );
    }
    
    // Request/Response DTOs
    public record ExpireCartRequest(String reason) {}
    public record ExpireCartResponse(String cartId, String status, String reason) {}
    public record ResendEventResponse(String cartId, String status, String eventType) {}
    public record RebuildProjectionRequest(String cartId) {}
    public record RebuildProjectionResponse(String cartId, String status) {}
}
