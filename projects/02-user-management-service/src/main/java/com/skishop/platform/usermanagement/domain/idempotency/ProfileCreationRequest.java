package com.skishop.platform.usermanagement.domain.idempotency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.Objects;

import com.skishop.platform.usermanagement.domain.model.Profile;

@Entity
@Table(name = "profile_creation_request")
public class ProfileCreationRequest {

    @Id
    @Column(name = "key_hash", length = 64, nullable = false)
    private String keyHash;

    @ManyToOne(optional = false)
    @JoinColumn(name = "profile_id")
    private Profile profile;

    @Column(name = "request_hash", length = 64, nullable = false)
    private String requestHash;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    protected ProfileCreationRequest() {
        // JPA
    }

    public ProfileCreationRequest(String keyHash, Profile profile, String requestHash) {
        this.keyHash = Objects.requireNonNull(keyHash);
        this.profile = Objects.requireNonNull(profile);
        this.requestHash = Objects.requireNonNull(requestHash);
        this.createdAt = OffsetDateTime.now();
    }

    public String getKeyHash() {
        return keyHash;
    }

    public Profile getProfile() {
        return profile;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
