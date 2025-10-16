package com.skishop.platform.product.application.backfill;

public record CatalogSnapshotRequestedEvent(String reason) {
    public static CatalogSnapshotRequestedEvent manualTrigger() {
        return new CatalogSnapshotRequestedEvent("manual");
    }
}
