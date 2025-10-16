package com.skishop.platform.usermanagement.domain.model;

import jakarta.persistence.Column;
import com.skishop.platform.usermanagement.domain.converter.EncryptedStringAttributeConverter;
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
import jakarta.persistence.Version;
import java.time.OffsetDateTime;
import java.util.Objects;

@Entity
@Table(name = "profile_preference")
public class ProfilePreference {

    @Id
    @Column(length = 26, nullable = false, updatable = false)
    private String id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "profile_id", nullable = false)
    private Profile profile;

    @Enumerated(EnumType.STRING)
    @Column(name = "preference_key", length = 64, nullable = false)
    private ProfilePreferenceKey key;

    @Convert(converter = EncryptedStringAttributeConverter.class)
    @Column(name = "preference_value", length = 256, nullable = false)
    private String value;

    @Column(name = "source", length = 64, nullable = false)
    private String source;

    @Enumerated(EnumType.STRING)
    @Column(name = "classification", length = 32)
    private ProfilePreferenceClassification classification;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected ProfilePreference() {
        // JPA
    }

    public ProfilePreference(
            String id,
            Profile profile,
            ProfilePreferenceKey key,
            String value,
            String source,
            ProfilePreferenceClassification classification) {
        this.id = Objects.requireNonNull(id);
        this.profile = Objects.requireNonNull(profile);
        this.key = Objects.requireNonNull(key);
        this.value = Objects.requireNonNull(value);
        this.source = Objects.requireNonNull(source);
        this.classification = classification;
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

    public ProfilePreferenceKey getKey() {
        return key;
    }

    public String getValue() {
        return value;
    }

    public String getSource() {
        return source;
    }

    public ProfilePreferenceClassification getClassification() {
        return classification;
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

    public void updateValue(String value, String source) {
        this.value = Objects.requireNonNull(value);
        this.source = Objects.requireNonNull(source);
    }

    public void updateClassification(ProfilePreferenceClassification classification) {
        this.classification = classification;
    }
}
