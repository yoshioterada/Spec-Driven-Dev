CREATE TABLE IF NOT EXISTS auth.inbound_event_log (
    event_id VARCHAR(64) PRIMARY KEY,
    event_type VARCHAR(128) NOT NULL,
    consumer_name VARCHAR(100) NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_inbound_event_log_consumer_processed
    ON auth.inbound_event_log (consumer_name, processed_at DESC);

CREATE INDEX IF NOT EXISTS idx_inbound_event_log_payload_hash
    ON auth.inbound_event_log (payload_hash);
