CREATE SCHEMA IF NOT EXISTS auth;

CREATE TABLE IF NOT EXISTS auth.session (
    session_id CHAR(26) PRIMARY KEY,
    user_id CHAR(26) NOT NULL,
    device_hash VARCHAR(128) NOT NULL,
    scopes_json JSONB NOT NULL,
    issued_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked BOOLEAN NOT NULL DEFAULT FALSE,
    revoked_at TIMESTAMPTZ,
    revoke_reason VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS auth.refresh_token (
    token_id CHAR(26) PRIMARY KEY,
    session_id CHAR(26) NOT NULL,
    jwt_id VARCHAR(255) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used BOOLEAN NOT NULL DEFAULT FALSE,
    used_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_refresh_token_session FOREIGN KEY (session_id)
        REFERENCES auth.session (session_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS auth.outbox_event (
    event_id CHAR(26) PRIMARY KEY,
    event_type VARCHAR(150) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    payload JSONB NOT NULL,
    correlation_id VARCHAR(64),
    trace_id VARCHAR(64),
    published BOOLEAN NOT NULL DEFAULT FALSE,
    published_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_session_user_device_active
    ON auth.session (user_id, device_hash)
    WHERE revoked = FALSE;

CREATE INDEX IF NOT EXISTS idx_session_user_expires
    ON auth.session (user_id, expires_at);

CREATE UNIQUE INDEX IF NOT EXISTS uq_refresh_token_jwt_id
    ON auth.refresh_token (jwt_id);

CREATE INDEX IF NOT EXISTS idx_refresh_token_session
    ON auth.refresh_token (session_id);

CREATE INDEX IF NOT EXISTS idx_outbox_published_occurred
    ON auth.outbox_event (published, occurred_at);
