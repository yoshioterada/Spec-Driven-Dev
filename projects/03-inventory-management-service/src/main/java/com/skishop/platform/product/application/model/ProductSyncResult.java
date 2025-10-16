package com.skishop.platform.product.application.model;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ProductSyncResult(
        UUID productId,
        String sku,
        SyncOutcome outcome,
        OffsetDateTime ingestedAt,
        OffsetDateTime lastSyncedAt,
        String checksum) {

    public enum SyncOutcome {
        CREATED,
        UPDATED,
        NO_CHANGE
    }

    public boolean created() {
        return outcome == SyncOutcome.CREATED;
    }

    public boolean updated() {
        return outcome == SyncOutcome.UPDATED;
    }

    public boolean noChange() {
        return outcome == SyncOutcome.NO_CHANGE;
    }
}
