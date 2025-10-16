package com.skishop.platform.product.domain.model;

import java.util.Locale;

/**
 * Represents the publication status lifecycle for a product aggregate. The allowed transitions are:
 * <ul>
 *   <li>DRAFT → PUBLISHED</li>
 *   <li>PUBLISHED → DISCONTINUED</li>
 *   <li>Idempotent transitions where the status does not change</li>
 * </ul>
 */
public enum PublishStatus {
    DRAFT,
    PUBLISHED,
    DISCONTINUED;

    public static PublishStatus from(String value) {
        if (value == null) {
            return DRAFT;
        }
        return PublishStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    public boolean canTransitionTo(PublishStatus target) {
        if (target == null) {
            return false;
        }
        if (this == target) {
            return true;
        }
        return switch (this) {
            case DRAFT -> target == PUBLISHED;
            case PUBLISHED -> target == DISCONTINUED;
            case DISCONTINUED -> false;
        };
    }

    public boolean isTerminal() {
        return this == DISCONTINUED;
    }
}
