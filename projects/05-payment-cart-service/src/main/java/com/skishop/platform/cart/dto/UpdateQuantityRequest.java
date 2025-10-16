package com.skishop.platform.cart.dto;

import jakarta.validation.constraints.Min;

/**
 * Request to update cart item quantity.
 */
public record UpdateQuantityRequest(
        @Min(value = 1, message = "Quantity must be at least 1")
        Integer quantity
) {
}
