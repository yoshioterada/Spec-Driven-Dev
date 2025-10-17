package com.skishop.platform.cart.event.inbound;

/**
 * Inbound event: User.Profile.Updated
 * Spec: §2.3.1 - Refreshes cart checkout defaults, shipping estimation
 */
public record UserProfileUpdatedEvent(
    String userId,
    String preferredAddress,
    String contactHash
) {}
