-- V5: Create outbox_events table (Transactional Outbox pattern)
-- Outbox events are written in the SAME database transaction as job_executions records.
-- A separate Outbox Relay process polls this table and publishes to Kafka.
-- This ensures DB state and Kafka messages are always consistent (no dual-write failures).

CREATE TABLE outbox_events (
    id              UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    aggregate_type  VARCHAR(50)  NOT NULL,
    aggregate_id    UUID         NOT NULL,
    event_type      VARCHAR(60)  NOT NULL,
    -- Kafka routing
    topic           VARCHAR(100) NOT NULL,
    partition_key   VARCHAR(100) NOT NULL,
    payload         JSONB        NOT NULL,
    -- Relay state
    status          VARCHAR(20)  NOT NULL DEFAULT 'PENDING'
                                 CHECK (status IN ('PENDING','PUBLISHED','FAILED')),
    retry_count     INTEGER      NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    published_at    TIMESTAMPTZ,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- Critical index: used by the Outbox Relay FOR UPDATE SKIP LOCKED polling query.
-- Only covers PENDING rows to keep it small and fast.
CREATE INDEX idx_outbox_pending
    ON outbox_events (status, next_attempt_at, created_at)
    WHERE status = 'PENDING';

CREATE INDEX idx_outbox_aggregate ON outbox_events (aggregate_type, aggregate_id);

COMMENT ON TABLE  outbox_events               IS 'Transactional outbox bridging PostgreSQL writes and Kafka publishing.';
COMMENT ON COLUMN outbox_events.partition_key IS 'Kafka partition key (usually job_id or execution_id) for ordering guarantees.';
COMMENT ON COLUMN outbox_events.retry_count   IS 'Number of relay attempts for this event (exponential backoff applied by relay).';
