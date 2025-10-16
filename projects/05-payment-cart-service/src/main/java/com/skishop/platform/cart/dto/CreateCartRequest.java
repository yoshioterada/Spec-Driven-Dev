package com.skishop.platform.cart.dto;

import com.skishop.platform.cart.domain.Channel;
import jakarta.validation.constraints.NotNull;

/**
 * Request to create a new cart.
 */
public record CreateCartRequest(
        @NotNull(message = "Channel is required")
        Channel channel,

        String userId
) {
}
