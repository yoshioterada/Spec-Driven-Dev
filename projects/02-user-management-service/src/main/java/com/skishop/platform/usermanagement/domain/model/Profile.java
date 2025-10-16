package com.skishop.platform.usermanagement.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Objects;

@Entity
@Table(name = "profile")
public class Profile {

    @Id
    @Column(length = 26, nullable = false, updatable = false)
    private String id;

    @Column(name = "first_name", length = 120, nullable = false)
    private String firstName;

    @Column(name = "last_name", length = 120, nullable = false)
    private String lastName;

    @Column(name = "email", length = 320, nullable = false, unique = true)
    private String email;

    @Column(name = "locale", length = 12, nullable = false)
    private String locale;

    @Column(name = "marketing_opt_in", nullable = false)
    private boolean marketingOptIn;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;

    @Column(name = "deleted_reason", length = 256)
    private String deletedReason;

    @Column(name = "anonymized", nullable = false)
    private boolean anonymized;

    @Column(name = "anonymized_at")
    private OffsetDateTime anonymizedAt;

    @Column(name = "anonymization_batch_id", length = 64)
    private String anonymizationBatchId;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected Profile() {
        // JPA
    }

    public Profile(String id, String firstName, String lastName, String email, Locale locale, boolean marketingOptIn) {
        this.id = Objects.requireNonNull(id);
        this.firstName = Objects.requireNonNull(firstName);
        this.lastName = Objects.requireNonNull(lastName);
        this.email = Objects.requireNonNull(email).toLowerCase(Locale.ROOT);
        this.locale = Objects.requireNonNull(locale).toLanguageTag();
        this.marketingOptIn = marketingOptIn;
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

    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(String firstName) {
        this.firstName = Objects.requireNonNull(firstName);
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = Objects.requireNonNull(lastName);
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = Objects.requireNonNull(email).toLowerCase(Locale.ROOT);
    }

    public Locale getLocale() {
        return Locale.forLanguageTag(locale);
    }

    public void setLocale(Locale locale) {
        this.locale = Objects.requireNonNull(locale).toLanguageTag();
    }

    public boolean isMarketingOptIn() {
        return marketingOptIn;
    }

    public void setMarketingOptIn(boolean marketingOptIn) {
        this.marketingOptIn = marketingOptIn;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public OffsetDateTime getDeletedAt() {
        return deletedAt;
    }

    public String getDeletedReason() {
        return deletedReason;
    }

    public boolean isAnonymized() {
        return anonymized;
    }

    public OffsetDateTime getAnonymizedAt() {
        return anonymizedAt;
    }

    public String getAnonymizationBatchId() {
        return anonymizationBatchId;
    }

    public long getVersion() {
        return version;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public void markDeleted(String reason) {
        if (this.deletedAt == null) {
            this.deletedAt = OffsetDateTime.now();
        }
        this.deletedReason = reason != null && reason.length() > 256 ? reason.substring(0, 256) : reason;
    }

    public void markAnonymized(String batchId) {
        this.anonymized = true;
        this.anonymizedAt = OffsetDateTime.now();
        this.anonymizationBatchId = batchId;
        this.marketingOptIn = false;
    }

    public void applyAnonymizedValues(String anonymizedFirstName, String anonymizedLastName, String anonymizedEmail, Locale anonymizedLocale) {
        this.firstName = Objects.requireNonNull(anonymizedFirstName);
        this.lastName = Objects.requireNonNull(anonymizedLastName);
        this.email = Objects.requireNonNull(anonymizedEmail);
        this.locale = Objects.requireNonNull(anonymizedLocale).toLanguageTag();
    }
}
