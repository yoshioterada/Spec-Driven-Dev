-- Support Service Core Schema
-- Creates tables for support case management, notes, attachments, SLA timers, and outbox events

-- Support Case main table
CREATE TABLE support_case (
    case_id VARCHAR(26) PRIMARY KEY,
    user_hash VARCHAR(64) NOT NULL,
    category VARCHAR(100) NOT NULL,
    severity VARCHAR(20) NOT NULL CHECK (severity IN ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW')),
    status VARCHAR(20) NOT NULL CHECK (status IN ('OPEN', 'IN_PROGRESS', 'ESCALATED', 'RESOLVED', 'CLOSED')),
    summary VARCHAR(500) NOT NULL,
    description TEXT,
    opened_at TIMESTAMPTZ NOT NULL,
    closed_at TIMESTAMPTZ,
    response_due_at TIMESTAMPTZ,
    resolution_due_at TIMESTAMPTZ,
    current_assignee_hash VARCHAR(64),
    escalation_level INTEGER NOT NULL DEFAULT 0,
    order_id VARCHAR(26),
    shipment_id VARCHAR(26),
    rma_id VARCHAR(26),
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ,
    CONSTRAINT chk_severity CHECK (severity IN ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW')),
    CONSTRAINT chk_status CHECK (status IN ('OPEN', 'IN_PROGRESS', 'ESCALATED', 'RESOLVED', 'CLOSED'))
);

-- Indexes for support_case
CREATE INDEX idx_support_case_status_severity ON support_case(status, severity);
CREATE INDEX idx_support_case_response_due ON support_case(response_due_at);
CREATE INDEX idx_support_case_resolution_due ON support_case(resolution_due_at);
CREATE INDEX idx_support_case_user_hash ON support_case(user_hash);
CREATE UNIQUE INDEX idx_support_case_order_id ON support_case(order_id) WHERE order_id IS NOT NULL;

-- Support Case Note table
CREATE TABLE support_case_note (
    note_id VARCHAR(26) PRIMARY KEY,
    case_id VARCHAR(26) NOT NULL REFERENCES support_case(case_id) ON DELETE RESTRICT,
    author_hash VARCHAR(64) NOT NULL,
    visibility VARCHAR(20) NOT NULL CHECK (visibility IN ('INTERNAL', 'CUSTOMER', 'PUBLIC')),
    content TEXT NOT NULL,
    content_hash VARCHAR(64),
    blob_key VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL
);

-- Index for support_case_note
CREATE INDEX idx_case_note_case_created ON support_case_note(case_id, created_at);

-- Support Case Attachment table
CREATE TABLE support_case_attachment (
    attachment_id VARCHAR(26) PRIMARY KEY,
    case_id VARCHAR(26) NOT NULL REFERENCES support_case(case_id) ON DELETE RESTRICT,
    file_name VARCHAR(255) NOT NULL,
    media_type VARCHAR(100) NOT NULL,
    storage_key VARCHAR(500) NOT NULL,
    size_bytes BIGINT NOT NULL CHECK (size_bytes <= 25000000),
    checksum VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL
);

-- Index for support_case_attachment
CREATE INDEX idx_case_attachment_case ON support_case_attachment(case_id);

-- Support Case SLA Timer table
CREATE TABLE support_case_sla_timer (
    timer_id VARCHAR(26) PRIMARY KEY,
    case_id VARCHAR(26) NOT NULL REFERENCES support_case(case_id) ON DELETE CASCADE,
    sla_type VARCHAR(20) NOT NULL CHECK (sla_type IN ('RESPONSE', 'RESOLUTION')),
    due_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('ACTIVE', 'SNOOZED', 'MET', 'BREACHED', 'CANCELLED')),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ
);

-- Indexes for support_case_sla_timer
CREATE INDEX idx_sla_timer_due_status ON support_case_sla_timer(due_at, status);
CREATE INDEX idx_sla_timer_case ON support_case_sla_timer(case_id);

-- Outbox Event table for transactional outbox pattern
CREATE TABLE outbox_event (
    event_id VARCHAR(26) PRIMARY KEY,
    aggregate_type VARCHAR(100) NOT NULL,
    aggregate_id VARCHAR(26) NOT NULL,
    event_type VARCHAR(200) NOT NULL,
    payload JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    dispatched_at TIMESTAMPTZ,
    attempt INTEGER NOT NULL DEFAULT 0,
    last_error TEXT
);

-- Indexes for outbox_event
CREATE INDEX idx_outbox_dispatched ON outbox_event(dispatched_at);
CREATE INDEX idx_outbox_created_attempt ON outbox_event(created_at, attempt);

-- Comments for documentation
COMMENT ON TABLE support_case IS 'Support case aggregate root for customer and staff support requests';
COMMENT ON TABLE support_case_note IS 'Notes and comments on support cases with visibility controls';
COMMENT ON TABLE support_case_attachment IS 'Metadata for files attached to support cases (actual files in Blob Storage)';
COMMENT ON TABLE support_case_sla_timer IS 'SLA timers for response and resolution deadlines';
COMMENT ON TABLE outbox_event IS 'Transactional outbox for reliable event publishing';
