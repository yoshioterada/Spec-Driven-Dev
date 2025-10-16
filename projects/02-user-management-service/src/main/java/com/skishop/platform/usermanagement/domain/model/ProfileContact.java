package com.skishop.platform.usermanagement.domain.model;

import com.skishop.platform.usermanagement.domain.converter.EncryptedStringAttributeConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.Objects;

@Entity
@Table(name = "profile_contact")
public class ProfileContact {

    @Id
    @Column(length = 26, nullable = false, updatable = false)
    private String id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "profile_id")
    private Profile profile;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel_type", length = 32, nullable = false)
    private ProfileContactChannel channelType;

    @Convert(converter = EncryptedStringAttributeConverter.class)
    @Column(name = "channel_value", length = 512, nullable = false)
    private String channelValue;

    @Column(name = "is_primary", nullable = false)
    private boolean primary;

    @Column(name = "verified_at")
    private OffsetDateTime verifiedAt;

    @Column(name = "verification_required", nullable = false)
    private boolean verificationRequired;

    @Column(name = "verification_due_at")
    private OffsetDateTime verificationDueAt;

    @Column(name = "bounce_at")
    private OffsetDateTime bounceAt;

    @Column(name = "bounce_reason", length = 256)
    private String bounceReason;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected ProfileContact() {
        // JPA
    }

    public ProfileContact(String id, Profile profile, ProfileContactChannel channelType, String channelValue, boolean primary) {
        this.id = Objects.requireNonNull(id);
        this.profile = Objects.requireNonNull(profile);
        this.channelType = Objects.requireNonNull(channelType);
        this.channelValue = Objects.requireNonNull(channelValue);
        this.primary = primary;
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

    public ProfileContactChannel getChannelType() {
        return channelType;
    }

    public String getChannelValue() {
        return channelValue;
    }

    public boolean isPrimary() {
        return primary;
    }

    public OffsetDateTime getVerifiedAt() {
        return verifiedAt;
    }

    public void markVerified(OffsetDateTime verifiedAt) {
        this.verifiedAt = verifiedAt;
        this.verificationRequired = false;
        this.verificationDueAt = null;
        this.bounceAt = null;
        this.bounceReason = null;
    }

    public void anonymize(String replacementValue) {
        this.channelValue = Objects.requireNonNull(replacementValue);
        this.verifiedAt = null;
        this.verificationRequired = false;
        this.verificationDueAt = null;
        this.bounceAt = null;
        this.bounceReason = null;
    }

    public boolean isVerificationRequired() {
        return verificationRequired;
    }

    public OffsetDateTime getVerificationDueAt() {
        return verificationDueAt;
    }

    public OffsetDateTime getBounceAt() {
        return bounceAt;
    }

    public String getBounceReason() {
        return bounceReason;
    }

    public void markBounced(String reason, OffsetDateTime occurredAt, OffsetDateTime reverifyAfter) {
        this.verifiedAt = null;
        this.verificationRequired = true;
        this.verificationDueAt = reverifyAfter;
        this.bounceAt = occurredAt;
        this.bounceReason = reason != null && reason.length() > 256 ? reason.substring(0, 256) : reason;
    }
}
