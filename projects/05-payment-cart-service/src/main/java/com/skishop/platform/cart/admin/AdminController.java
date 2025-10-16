package com.skishop.platform.cart.admin;

import com.skishop.platform.cart.dto.CartDetailDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Admin REST controller for operational tooling.
 * Protected endpoints for cart recovery, saga replay, and monitoring.
 */
@RestController
@RequestMapping("/api/v1/admin/carts")
@Tag(name = "Cart Admin", description = "Administrative operations for cart management")
public class AdminController {

    private final AdminService adminService;

    public AdminController(AdminService adminService) {
        this.adminService = adminService;
    }

    /**
     * Recover an abandoned cart.
     */
    @PostMapping("/{cartId}/recover")
    @Operation(summary = "Recover abandoned cart", description = "Reactivates an abandoned cart for customer")
    public ResponseEntity<CartDetailDto> recoverCart(
            @PathVariable String cartId,
            @RequestHeader("X-Admin-Reason") String adminReason,
            @RequestHeader(value = "X-Admin-User", defaultValue = "system") String adminUser) {

        CartDetailDto cart = adminService.recoverCart(cartId, adminReason, adminUser);
        return ResponseEntity.ok(cart);
    }

    /**
     * Restart a failed checkout saga.
     */
    @PostMapping("/checkout-saga/{sagaId}/restart")
    @Operation(summary = "Restart failed checkout", description = "Restarts a failed checkout saga")
    public ResponseEntity<Void> restartCheckout(
            @PathVariable String sagaId,
            @RequestHeader("X-Admin-Reason") String adminReason,
            @RequestHeader(value = "X-Admin-User", defaultValue = "system") String adminUser) {

        adminService.restartCheckout(sagaId, adminReason, adminUser);
        return ResponseEntity.ok().build();
    }

    /**
     * Replay failed outbox events.
     */
    @PostMapping("/outbox/replay")
    @Operation(summary = "Replay failed events", description = "Retries all failed outbox events")
    public ResponseEntity<Void> replayOutbox(
            @RequestHeader("X-Admin-Reason") String adminReason,
            @RequestHeader(value = "X-Admin-User", defaultValue = "system") String adminUser) {

        adminService.replayOutbox(adminReason, adminUser);
        return ResponseEntity.ok().build();
    }

    /**
     * Get abandoned cart statistics.
     */
    @GetMapping("/abandoned/stats")
    @Operation(summary = "Get abandoned cart stats", description = "Returns statistics on abandoned carts")
    public ResponseEntity<AdminService.AbandonedCartStats> getAbandonedCartStats() {
        AdminService.AbandonedCartStats stats = adminService.getAbandonedCartStats();
        return ResponseEntity.ok(stats);
    }
}
