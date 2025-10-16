package com.skishop.platform.authentication.domain.model;

import com.skishop.platform.authentication.domain.support.UlidGenerator;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

@Entity
@Table(name = "mfa_fido_credential", schema = "auth",
        uniqueConstraints = @UniqueConstraint(name = "uq_mfa_fido_credential_id", columnNames = "credential_id"))
public class MfaFidoCredential extends AuditableEntity {

    @Id
    @Column(name = "id", length = 26, nullable = false, updatable = false)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "method_id", nullable = false)
    private MfaMethod method;

    @Column(name = "credential_id", length = 255, nullable = false)
    private String credentialId;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "public_key_cose", nullable = false)
    private byte[] publicKeyCose;

    @Column(name = "signature_count", nullable = false)
    private long signatureCount;

    @Column(name = "attestation_format", length = 50, nullable = false)
    private String attestationFormat;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "mfa_fido_transport", schema = "auth",
        joinColumns = @JoinColumn(name = "fido_credential_id"))
    @Column(name = "transport", length = 50, nullable = false)
    private Set<String> transports = new LinkedHashSet<>();

    @Column(name = "backup_eligible", nullable = false)
    private boolean backupEligible;

    @Column(name = "backup_state", nullable = false)
    private boolean backupState;

    @Column(name = "uv_initialized", nullable = false)
    private boolean userVerificationInitialized;

    @Column(name = "last_asserted_at")
    private Instant lastAssertedAt;

    @Column(name = "challenge_ciphertext", length = 512)
    private String challengeCiphertext;

    @Column(name = "challenge_iv", length = 64)
    private String challengeIv;

    @Column(name = "challenge_expires_at")
    private Instant challengeExpiresAt;

    @PrePersist
    void ensureId() {
        if (this.id == null) {
            this.id = UlidGenerator.nextUlid();
        }
    }

    public String getId() {
        return id;
    }

    public MfaMethod getMethod() {
        return method;
    }

    public void setMethod(MfaMethod method) {
        this.method = method;
    }

    public String getCredentialId() {
        return credentialId;
    }

    public void setCredentialId(String credentialId) {
        this.credentialId = credentialId;
    }

    public byte[] getPublicKeyCose() {
        return publicKeyCose;
    }

    public void setPublicKeyCose(byte[] publicKeyCose) {
        this.publicKeyCose = publicKeyCose;
    }

    public long getSignatureCount() {
        return signatureCount;
    }

    public void setSignatureCount(long signatureCount) {
        this.signatureCount = signatureCount;
    }

    public String getAttestationFormat() {
        return attestationFormat;
    }

    public void setAttestationFormat(String attestationFormat) {
        this.attestationFormat = attestationFormat;
    }

    public Set<String> getTransports() {
        return Collections.unmodifiableSet(transports);
    }

    public void setTransports(Set<String> transports) {
        this.transports = transports == null ? new LinkedHashSet<>() : new LinkedHashSet<>(transports);
    }

    public boolean isBackupEligible() {
        return backupEligible;
    }

    public void setBackupEligible(boolean backupEligible) {
        this.backupEligible = backupEligible;
    }

    public boolean isBackupState() {
        return backupState;
    }

    public void setBackupState(boolean backupState) {
        this.backupState = backupState;
    }

    public boolean isUserVerificationInitialized() {
        return userVerificationInitialized;
    }

    public void setUserVerificationInitialized(boolean userVerificationInitialized) {
        this.userVerificationInitialized = userVerificationInitialized;
    }

    public Instant getLastAssertedAt() {
        return lastAssertedAt;
    }

    public void setLastAssertedAt(Instant lastAssertedAt) {
        this.lastAssertedAt = lastAssertedAt;
    }

    public void incrementSignatureCount(long newCount, Instant assertedAt) {
        this.signatureCount = newCount;
        this.lastAssertedAt = assertedAt;
    }

    public String getChallengeCiphertext() {
        return challengeCiphertext;
    }

    public void setChallengeCiphertext(String challengeCiphertext) {
        this.challengeCiphertext = challengeCiphertext;
    }

    public String getChallengeIv() {
        return challengeIv;
    }

    public void setChallengeIv(String challengeIv) {
        this.challengeIv = challengeIv;
    }

    public Instant getChallengeExpiresAt() {
        return challengeExpiresAt;
    }

    public void setChallengeExpiresAt(Instant challengeExpiresAt) {
        this.challengeExpiresAt = challengeExpiresAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MfaFidoCredential that)) {
            return false;
        }
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
