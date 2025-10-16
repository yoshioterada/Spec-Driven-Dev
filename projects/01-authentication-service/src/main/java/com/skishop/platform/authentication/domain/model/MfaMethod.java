package com.skishop.platform.authentication.domain.model;

import com.skishop.platform.authentication.domain.support.UlidGenerator;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

@Entity
@Table(name = "mfa_method", schema = "auth")
public class MfaMethod extends AuditableEntity {

    @Id
    @Column(name = "method_id", length = 26, nullable = false, updatable = false)
    private String id;

    @Column(name = "user_id", length = 26, nullable = false)
    private String userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "method_type", length = 30, nullable = false)
    private MfaMethodType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 30, nullable = false)
    private MfaStatus status = MfaStatus.PENDING;

    @Column(name = "secret_ciphertext", length = 512)
    private String secretCiphertext;

    @Column(name = "secret_iv", length = 64)
    private String secretIv;

    @Column(name = "secret_version")
    private int secretVersion = 1;

    @Column(name = "issuer", length = 100)
    private String issuer;

    @Column(name = "account_name", length = 255)
    private String accountName;

    @Column(name = "last_verified_counter")
    private Long lastVerifiedCounter;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @OneToMany(mappedBy = "method", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private Set<MfaBackupCode> backupCodes = new LinkedHashSet<>();

    @OneToMany(mappedBy = "method", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private Set<MfaAuditEvent> auditEvents = new LinkedHashSet<>();

    @OneToMany(mappedBy = "method", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private Set<MfaFidoCredential> fidoCredentials = new LinkedHashSet<>();

    @Column(name = "pending_challenge_ciphertext", length = 512)
    private String pendingChallengeCiphertext;

    @Column(name = "pending_challenge_iv", length = 64)
    private String pendingChallengeIv;

    @Column(name = "pending_challenge_expires_at")
    private Instant pendingChallengeExpiresAt;

    @PrePersist
    void ensureId() {
        if (this.id == null) {
            this.id = UlidGenerator.nextUlid();
        }
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public MfaMethodType getType() {
        return type;
    }

    public void setType(MfaMethodType type) {
        this.type = type;
    }

    public MfaStatus getStatus() {
        return status;
    }

    public void setStatus(MfaStatus status) {
        this.status = status;
    }

    public String getSecretCiphertext() {
        return secretCiphertext;
    }

    public void setSecretCiphertext(String secretCiphertext) {
        this.secretCiphertext = secretCiphertext;
    }

    public String getSecretIv() {
        return secretIv;
    }

    public void setSecretIv(String secretIv) {
        this.secretIv = secretIv;
    }

    public int getSecretVersion() {
        return secretVersion;
    }

    public void setSecretVersion(int secretVersion) {
        this.secretVersion = secretVersion;
    }

    public String getIssuer() {
        return issuer;
    }

    public void setIssuer(String issuer) {
        this.issuer = issuer;
    }

    public String getAccountName() {
        return accountName;
    }

    public void setAccountName(String accountName) {
        this.accountName = accountName;
    }

    public Long getLastVerifiedCounter() {
        return lastVerifiedCounter;
    }

    public void setLastVerifiedCounter(Long lastVerifiedCounter) {
        this.lastVerifiedCounter = lastVerifiedCounter;
    }

    public Instant getVerifiedAt() {
        return verifiedAt;
    }

    public void setVerifiedAt(Instant verifiedAt) {
        this.verifiedAt = verifiedAt;
    }

    public Set<MfaBackupCode> getBackupCodes() {
        return Collections.unmodifiableSet(backupCodes);
    }

    public void addBackupCode(MfaBackupCode backupCode) {
        Objects.requireNonNull(backupCode, "backupCode must not be null");
        backupCode.setMethod(this);
        this.backupCodes.add(backupCode);
    }

    public void removeBackupCodes() {
        for (MfaBackupCode code : new LinkedHashSet<>(backupCodes)) {
            code.setMethod(null);
        }
        this.backupCodes.clear();
    }

    public Set<MfaAuditEvent> getAuditEvents() {
        return Collections.unmodifiableSet(auditEvents);
    }

    public void addAuditEvent(MfaAuditEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        event.setMethod(this);
        this.auditEvents.add(event);
    }

    public void clearAuditEvents() {
        for (MfaAuditEvent event : new LinkedHashSet<>(auditEvents)) {
            event.setMethod(null);
        }
        this.auditEvents.clear();
    }

    public Set<MfaFidoCredential> getFidoCredentials() {
        return Collections.unmodifiableSet(fidoCredentials);
    }

    public void addFidoCredential(MfaFidoCredential credential) {
        Objects.requireNonNull(credential, "credential must not be null");
        credential.setMethod(this);
        this.fidoCredentials.add(credential);
    }

    public void clearFidoCredentials() {
        for (MfaFidoCredential credential : new LinkedHashSet<>(fidoCredentials)) {
            credential.setMethod(null);
        }
        this.fidoCredentials.clear();
    }

    public String getPendingChallengeCiphertext() {
        return pendingChallengeCiphertext;
    }

    public void setPendingChallengeCiphertext(String pendingChallengeCiphertext) {
        this.pendingChallengeCiphertext = pendingChallengeCiphertext;
    }

    public String getPendingChallengeIv() {
        return pendingChallengeIv;
    }

    public void setPendingChallengeIv(String pendingChallengeIv) {
        this.pendingChallengeIv = pendingChallengeIv;
    }

    public Instant getPendingChallengeExpiresAt() {
        return pendingChallengeExpiresAt;
    }

    public void setPendingChallengeExpiresAt(Instant pendingChallengeExpiresAt) {
        this.pendingChallengeExpiresAt = pendingChallengeExpiresAt;
    }

    public void markActive(Instant verifiedAt, long counter) {
        this.status = MfaStatus.ACTIVE;
        this.verifiedAt = verifiedAt;
        this.lastVerifiedCounter = counter;
    }

    public void disable(Instant disabledAt) {
        this.status = MfaStatus.DISABLED;
        this.verifiedAt = disabledAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        MfaMethod mfaMethod = (MfaMethod) o;
        return Objects.equals(id, mfaMethod.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
