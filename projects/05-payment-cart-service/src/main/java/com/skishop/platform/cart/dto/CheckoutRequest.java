package com.skishop.platform.cart.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.Map;

/**
 * Request to initiate checkout.
 */
public record CheckoutRequest(
        @NotBlank(message = "Shipping address is required")
        String shippingAddress,

        String billingAddress,

        Map<String, String> metadata
) {
}
