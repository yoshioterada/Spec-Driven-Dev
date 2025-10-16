package com.skishop.platform.inventory.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "bundle", schema = "inventory")
public class BundleEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false, length = 26)
    private String id;

    @Column(name = "bundle_sku", nullable = false, length = 64, unique = true)
    private String bundleSku;

    @Column(name = "display_name", nullable = false, length = 255)
    private String displayName;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected BundleEntity() {
        // JPA
    }

    public BundleEntity(
            String id, String bundleSku, String displayName, boolean active, OffsetDateTime createdAt, OffsetDateTime updatedAt) {
        this.id = id;
        this.bundleSku = bundleSku;
        this.displayName = displayName;
        this.active = active;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public String getId() {
        return id;
    }

    public String getBundleSku() {
        return bundleSku;
    }

    public String getDisplayName() {
        return displayName;
    }

    public boolean isActive() {
        return active;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void update(String displayName, boolean active, OffsetDateTime timestamp) {
        this.displayName = displayName;
        this.active = active;
        this.updatedAt = timestamp;
    }
}
