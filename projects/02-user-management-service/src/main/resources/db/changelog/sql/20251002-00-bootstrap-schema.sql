-- Core profile table
CREATE TABLE IF NOT EXISTS profile (
    id varchar(26) PRIMARY KEY,
    first_name varchar(120) NOT NULL,
    last_name varchar(120) NOT NULL,
    email varchar(320) NOT NULL,
    locale varchar(12) NOT NULL,
    marketing_opt_in boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted_at timestamptz,
    deleted_reason varchar(256),
    anonymized boolean NOT NULL DEFAULT false,
    anonymized_at timestamptz,
    anonymization_batch_id varchar(64),
    version bigint NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_profile_email ON profile (email);
CREATE INDEX IF NOT EXISTS idx_profile_deleted_at ON profile (deleted_at);
CREATE INDEX IF NOT EXISTS idx_profile_anonymized ON profile (anonymized, anonymized_at);

-- Profile session projections used for authentication event consumers
CREATE TABLE IF NOT EXISTS profile_session_projection (
    profile_id varchar(26) PRIMARY KEY,
    last_authenticated_at timestamptz,
    last_failed_at timestamptz,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_profile_session_projection_profile FOREIGN KEY (profile_id) REFERENCES profile(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_profile_session_last_auth ON profile_session_projection (last_authenticated_at DESC);

-- Contact channels linked to a profile
CREATE TABLE IF NOT EXISTS profile_contact (
    id varchar(26) PRIMARY KEY,
    profile_id varchar(26) NOT NULL,
    channel_type varchar(32) NOT NULL,
    channel_value text NOT NULL,
    is_primary boolean NOT NULL DEFAULT false,
    verified_at timestamptz,
    verification_required boolean NOT NULL DEFAULT false,
    verification_due_at timestamptz,
    bounce_at timestamptz,
    bounce_reason varchar(256),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_profile_contact_profile_channel UNIQUE (profile_id, channel_type),
    CONSTRAINT fk_profile_contact_profile FOREIGN KEY (profile_id) REFERENCES profile(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_profile_contact_profile ON profile_contact (profile_id);
CREATE INDEX IF NOT EXISTS idx_profile_contact_primary ON profile_contact (is_primary);
CREATE INDEX IF NOT EXISTS idx_profile_contact_verification ON profile_contact (verification_required, verification_due_at);

-- Stored preferences per profile
CREATE TABLE IF NOT EXISTS profile_preference (
    id varchar(26) PRIMARY KEY,
    profile_id varchar(26) NOT NULL,
    preference_key varchar(64) NOT NULL,
    preference_value text NOT NULL,
    source varchar(64) NOT NULL,
    classification varchar(32),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version bigint NOT NULL DEFAULT 0,
    CONSTRAINT fk_profile_preference_profile FOREIGN KEY (profile_id) REFERENCES profile(id) ON DELETE CASCADE,
    CONSTRAINT uq_profile_preference_profile_key UNIQUE (profile_id, preference_key)
);
CREATE INDEX IF NOT EXISTS idx_profile_preference_profile ON profile_preference (profile_id);

-- Consent ledger linked to profile
ALTER TABLE IF EXISTS profile_consent DROP CONSTRAINT IF EXISTS uq_profile_consent;

CREATE TABLE IF NOT EXISTS profile_consent (
    id varchar(26) PRIMARY KEY,
    profile_id varchar(26) NOT NULL,
    consent_type varchar(64) NOT NULL,
    granted boolean NOT NULL DEFAULT false,
    granted_at timestamptz,
    granted_by varchar(64),
    revoked_at timestamptz,
    revoked_by varchar(64),
    source varchar(64) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version bigint NOT NULL DEFAULT 0,
    CONSTRAINT fk_profile_consent_profile FOREIGN KEY (profile_id) REFERENCES profile(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_profile_consent_profile_type_updated ON profile_consent (profile_id, consent_type, updated_at DESC);

-- Privacy deletion workflow requests
CREATE TABLE IF NOT EXISTS profile_deletion_request (
    id varchar(26) PRIMARY KEY,
    profile_id varchar(26) NOT NULL,
    requested_by varchar(64) NOT NULL,
    reason varchar(256),
    status varchar(32) NOT NULL DEFAULT 'REQUESTED',
    batch_id varchar(64),
    requested_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    processed_at timestamptz,
    last_error text,
    backup_code varchar(64),
    CONSTRAINT fk_profile_deletion_profile FOREIGN KEY (profile_id) REFERENCES profile(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_profile_deletion_status ON profile_deletion_request (status, requested_at);
CREATE INDEX IF NOT EXISTS idx_profile_deletion_profile ON profile_deletion_request (profile_id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_profile_deletion_backup_code ON profile_deletion_request (backup_code) WHERE backup_code IS NOT NULL;

-- Encrypted anonymisation backups
CREATE TABLE IF NOT EXISTS profile_anonymization_backup (
    id varchar(26) PRIMARY KEY,
    profile_id varchar(26) NOT NULL,
    batch_id varchar(64) NOT NULL,
    backup_code varchar(64) NOT NULL,
    payload_encrypted text NOT NULL,
    expires_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    consumed_at timestamptz,
    CONSTRAINT fk_profile_anonymization_backup_profile FOREIGN KEY (profile_id) REFERENCES profile(id) ON DELETE CASCADE,
    CONSTRAINT uq_profile_anonymization_backup_code UNIQUE (backup_code)
);
CREATE INDEX IF NOT EXISTS idx_profile_anonymization_backup_expires ON profile_anonymization_backup (expires_at);
CREATE INDEX IF NOT EXISTS idx_profile_anonymization_backup_profile ON profile_anonymization_backup (profile_id);

-- Idempotency ledger for profile creation
CREATE TABLE IF NOT EXISTS profile_creation_request (
    key_hash varchar(64) PRIMARY KEY,
    profile_id varchar(26) NOT NULL,
    request_hash varchar(64) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_profile_creation_profile FOREIGN KEY (profile_id) REFERENCES profile(id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_profile_creation_request_hash ON profile_creation_request (request_hash);
CREATE INDEX IF NOT EXISTS idx_profile_creation_request_created_at ON profile_creation_request (created_at);

-- Profile audit trail
CREATE TABLE IF NOT EXISTS profile_audit (
    id varchar(26) PRIMARY KEY,
    profile_id varchar(26) NOT NULL,
    action varchar(32) NOT NULL,
    changed_fields text,
    before_hash varchar(128),
    after_hash varchar(128) NOT NULL,
    occurred_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    correlation_id varchar(64),
    trace_id varchar(64),
    CONSTRAINT fk_profile_audit_profile FOREIGN KEY (profile_id) REFERENCES profile(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_profile_audit_profile ON profile_audit (profile_id, occurred_at);

-- Role assignments per profile
CREATE TABLE IF NOT EXISTS role_assignment (
    id varchar(26) PRIMARY KEY,
    profile_id varchar(26) NOT NULL,
    role varchar(32) NOT NULL,
    status varchar(32) NOT NULL,
    approval_required boolean NOT NULL DEFAULT false,
    approval_expires_at timestamptz,
    requested_by varchar(64),
    requested_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    granted_by varchar(64),
    granted_at timestamptz,
    revoked_by varchar(64),
    revoked_at timestamptz,
    version bigint NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_role_assignment_profile FOREIGN KEY (profile_id) REFERENCES profile(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_role_assignment_profile ON role_assignment (profile_id);
CREATE INDEX IF NOT EXISTS idx_role_assignment_status ON role_assignment (status);
CREATE INDEX IF NOT EXISTS idx_role_assignment_role ON role_assignment (role);

-- Role approval workflow
CREATE TABLE IF NOT EXISTS role_approval (
    id varchar(26) PRIMARY KEY,
    role_assignment_id varchar(26) NOT NULL,
    status varchar(32) NOT NULL,
    requested_by varchar(64) NOT NULL,
    requested_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    approver_id varchar(64),
    approver_role varchar(32),
    decision_at timestamptz,
    decision_reason varchar(512),
    expires_at timestamptz,
    version bigint NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_role_approval_assignment FOREIGN KEY (role_assignment_id) REFERENCES role_assignment(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_role_approval_assignment ON role_approval (role_assignment_id);
CREATE INDEX IF NOT EXISTS idx_role_approval_status ON role_approval (status);

-- Role audit trail
CREATE TABLE IF NOT EXISTS role_audit (
    id varchar(26) PRIMARY KEY,
    role_assignment_id varchar(26) NOT NULL,
    action varchar(64) NOT NULL,
    actor_id varchar(64) NOT NULL,
    actor_role varchar(32),
    detail text,
    occurred_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_role_audit_assignment FOREIGN KEY (role_assignment_id) REFERENCES role_assignment(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_role_audit_assignment ON role_audit (role_assignment_id, occurred_at);

-- Transactional outbox for domain events
CREATE TABLE IF NOT EXISTS outbox_event (
    id varchar(26) PRIMARY KEY,
    aggregate_type varchar(128) NOT NULL,
    aggregate_id varchar(64) NOT NULL,
    event_type varchar(128) NOT NULL,
    payload text NOT NULL,
    metadata text,
    occurred_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    processed_at timestamptz,
    status varchar(32) NOT NULL DEFAULT 'PENDING',
    retry_count integer NOT NULL DEFAULT 0,
    last_error text,
    signature varchar(256) NOT NULL,
    signature_key_id varchar(128) NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_outbox_event_status ON outbox_event (status, created_at);
CREATE INDEX IF NOT EXISTS idx_outbox_event_topic ON outbox_event (aggregate_type, aggregate_id);
