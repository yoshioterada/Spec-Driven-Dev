package com.skishop.platform.usermanagement.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.OffsetDateTime;
import java.util.Objects;

@Entity
@Table(name = "profile_consent")
public class ProfileConsent {

    @Id
    @Column(length = 26, nullable = false, updatable = false)
    private String id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "profile_id", nullable = false)
    private Profile profile;

    @Enumerated(EnumType.STRING)
    @Column(name = "consent_type", length = 64, nullable = false)
    private ProfileConsentType type;

    @Column(name = "granted", nullable = false)
    private boolean granted;

    @Column(name = "granted_at")
    private OffsetDateTime grantedAt;

    @Column(name = "granted_by", length = 64)
    private String grantedBy;

    @Column(name = "revoked_at")
    private OffsetDateTime revokedAt;

    @Column(name = "revoked_by", length = 64)
    private String revokedBy;

    @Column(name = "source", length = 64, nullable = false)
    private String source;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected ProfileConsent() {
        // JPA
    }

    public ProfileConsent(
            String id,
            Profile profile,
            ProfileConsentType type,
            boolean granted,
            OffsetDateTime grantedAt,
            String grantedBy,
            String source) {
        this.id = Objects.requireNonNull(id);
        this.profile = Objects.requireNonNull(profile);
        this.type = Objects.requireNonNull(type);
        this.granted = granted;
        this.grantedAt = grantedAt;
        this.grantedBy = grantedBy;
        this.source = Objects.requireNonNull(source);
    }

    @PrePersist
    void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }

    public String getId() {
        return id;
    }

    public Profile getProfile() {
        return profile;
    }

    public ProfileConsentType getType() {
        return type;
    }

    public boolean isGranted() {
        return granted;
    }

    public OffsetDateTime getGrantedAt() {
        return grantedAt;
    }

    public String getGrantedBy() {
        return grantedBy;
    }

    public OffsetDateTime getRevokedAt() {
        return revokedAt;
    }

    public String getRevokedBy() {
        return revokedBy;
    }

    public String getSource() {
        return source;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }

    public void grant(OffsetDateTime grantedAt, String grantedBy) {
        this.granted = true;
        this.grantedAt = grantedAt;
        this.grantedBy = grantedBy;
        this.revokedAt = null;
        this.revokedBy = null;
    }

    public void revoke(OffsetDateTime revokedAt, String revokedBy) {
        this.granted = false;
        this.revokedAt = revokedAt;
        this.revokedBy = revokedBy;
    }
}
