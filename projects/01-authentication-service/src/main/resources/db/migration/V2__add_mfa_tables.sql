CREATE TABLE IF NOT EXISTS auth.mfa_method (
    method_id VARCHAR(26) PRIMARY KEY,
    user_id VARCHAR(26) NOT NULL,
    method_type VARCHAR(30) NOT NULL,
    status VARCHAR(30) NOT NULL,
    secret_ciphertext VARCHAR(512) NOT NULL,
    secret_iv VARCHAR(64) NOT NULL,
    secret_version INTEGER NOT NULL,
    issuer VARCHAR(100) NOT NULL,
    account_name VARCHAR(255) NOT NULL,
    last_verified_counter BIGINT,
    verified_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS auth.mfa_backup_code (
    backup_code_id VARCHAR(26) PRIMARY KEY,
    method_id VARCHAR(26) NOT NULL,
    code_hash VARCHAR(128) NOT NULL,
    used BOOLEAN NOT NULL DEFAULT FALSE,
    used_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_mfa_backup_code_method FOREIGN KEY (method_id)
        REFERENCES auth.mfa_method (method_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS auth.mfa_audit_event (
    audit_event_id VARCHAR(26) PRIMARY KEY,
    method_id VARCHAR(26),
    user_id VARCHAR(26) NOT NULL,
    action VARCHAR(64) NOT NULL,
    actor VARCHAR(64) NOT NULL,
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    occurred_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_mfa_audit_event_method FOREIGN KEY (method_id)
        REFERENCES auth.mfa_method (method_id) ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS idx_mfa_method_user ON auth.mfa_method (user_id);
CREATE INDEX IF NOT EXISTS idx_mfa_method_user_status ON auth.mfa_method (user_id, status);
CREATE UNIQUE INDEX IF NOT EXISTS uq_mfa_method_user_type_active
    ON auth.mfa_method (user_id, method_type)
    WHERE status <> 'DISABLED';

CREATE UNIQUE INDEX IF NOT EXISTS uq_mfa_backup_code_method_hash
    ON auth.mfa_backup_code (method_id, code_hash);

CREATE INDEX IF NOT EXISTS idx_mfa_backup_code_method_used
    ON auth.mfa_backup_code (method_id)
    WHERE used = FALSE;

CREATE INDEX IF NOT EXISTS idx_mfa_audit_event_user_occurred
    ON auth.mfa_audit_event (user_id, occurred_at DESC);

CREATE INDEX IF NOT EXISTS idx_mfa_audit_event_method
    ON auth.mfa_audit_event (method_id);
