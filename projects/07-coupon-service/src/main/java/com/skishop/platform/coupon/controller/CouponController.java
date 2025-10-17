package com.skishop.platform.coupon.controller;

import com.skishop.platform.coupon.application.CouponApplicationService;
import com.skishop.platform.coupon.dto.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/coupons")
@Tag(name = "Coupon Management", description = "Coupon issuance, validation, and assignment APIs")
public class CouponController {

    private final CouponApplicationService couponService;

    public CouponController(CouponApplicationService couponService) {
        this.couponService = couponService;
    }

    @PostMapping
    @Operation(summary = "Issue a new coupon", description = "Creates a new coupon for a campaign")
    public ResponseEntity<CouponDto> issueCoupon(@Valid @RequestBody IssueCouponRequest request) {
        CouponDto coupon = couponService.issueCoupon(request);
        return new ResponseEntity<>(coupon, HttpStatus.CREATED);
    }

    @PostMapping("/{couponId}/assign")
    @Operation(summary = "Assign coupon to customer", description = "Assigns a coupon to a specific customer")
    public ResponseEntity<Void> assignCoupon(
            @PathVariable String couponId,
            @Valid @RequestBody AssignCouponRequest request) {
        couponService.assignCoupon(couponId, request);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/validate")
    @Operation(summary = "Validate coupon", description = "Validates a coupon for checkout")
    public ResponseEntity<ValidationResultDto> validateCoupon(@Valid @RequestBody ValidateCouponRequest request) {
        ValidationResultDto result = couponService.validateCoupon(request);
        return ResponseEntity.ok(result);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get coupon details", description = "Retrieves detailed information about a specific coupon")
    public ResponseEntity<CouponDto> getCoupon(@PathVariable String id) {
        CouponDto coupon = couponService.getCoupon(id);
        return ResponseEntity.ok(coupon);
    }
}
