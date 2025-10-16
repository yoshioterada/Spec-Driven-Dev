CREATE TABLE IF NOT EXISTS auth.mfa_fido_credential (
    id VARCHAR(26) PRIMARY KEY,
    method_id VARCHAR(26) NOT NULL,
    credential_id VARCHAR(255) NOT NULL,
    public_key_cose BYTEA NOT NULL,
    signature_count BIGINT NOT NULL,
    attestation_format VARCHAR(50) NOT NULL,
    backup_eligible BOOLEAN NOT NULL,
    backup_state BOOLEAN NOT NULL,
    uv_initialized BOOLEAN NOT NULL,
    last_asserted_at TIMESTAMPTZ,
    challenge_ciphertext VARCHAR(512),
    challenge_iv VARCHAR(64),
    challenge_expires_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_mfa_fido_method FOREIGN KEY (method_id)
        REFERENCES auth.mfa_method (method_id) ON DELETE CASCADE,
    CONSTRAINT uq_mfa_fido_credential_id UNIQUE (credential_id)
);

CREATE TABLE IF NOT EXISTS auth.mfa_fido_transport (
    fido_credential_id VARCHAR(26) NOT NULL,
    transport VARCHAR(50) NOT NULL,
    CONSTRAINT pk_mfa_fido_transport PRIMARY KEY (fido_credential_id, transport),
    CONSTRAINT fk_mfa_fido_transport_credential FOREIGN KEY (fido_credential_id)
        REFERENCES auth.mfa_fido_credential (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_mfa_fido_method ON auth.mfa_fido_credential (method_id);
CREATE INDEX IF NOT EXISTS idx_mfa_fido_last_asserted_at ON auth.mfa_fido_credential (last_asserted_at DESC);
