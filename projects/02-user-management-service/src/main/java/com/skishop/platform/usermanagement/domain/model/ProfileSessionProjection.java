package com.skishop.platform.usermanagement.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.Objects;

@Entity
@Table(name = "profile_session_projection")
public class ProfileSessionProjection {

    @Id
    @Column(name = "profile_id", length = 26, nullable = false, updatable = false)
    private String profileId;

    @Column(name = "last_authenticated_at")
    private OffsetDateTime lastAuthenticatedAt;

    @Column(name = "last_failed_at")
    private OffsetDateTime lastFailedAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected ProfileSessionProjection() {
        // JPA
    }

    public ProfileSessionProjection(String profileId) {
        this.profileId = Objects.requireNonNull(profileId, "profileId must not be null");
    }

    @PrePersist
    void onPersist() {
        this.updatedAt = OffsetDateTime.now();
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = OffsetDateTime.now();
    }

    public String getProfileId() {
        return profileId;
    }

    public OffsetDateTime getLastAuthenticatedAt() {
        return lastAuthenticatedAt;
    }

    public void setLastAuthenticatedAt(OffsetDateTime lastAuthenticatedAt) {
        this.lastAuthenticatedAt = lastAuthenticatedAt;
    }

    public OffsetDateTime getLastFailedAt() {
        return lastFailedAt;
    }

    public void setLastFailedAt(OffsetDateTime lastFailedAt) {
        this.lastFailedAt = lastFailedAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }
}
