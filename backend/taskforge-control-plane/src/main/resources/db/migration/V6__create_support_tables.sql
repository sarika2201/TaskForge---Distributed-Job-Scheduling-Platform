-- V6: Create support tables: dead_letter_jobs, worker_nodes, worker_heartbeats, audit_logs, idempotency_records

-- ---- Dead Letter Queue --------------------------------------------------------

CREATE TABLE dead_letter_jobs (
    id                   UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    -- Each DLQ entry is linked 1:1 to the terminal execution that failed.
    execution_id         UUID        NOT NULL UNIQUE REFERENCES job_executions(id),
    job_id               UUID        NOT NULL REFERENCES jobs(id),
    failure_reason       TEXT        NOT NULL,
    last_error_code      VARCHAR(64),
    attempt_count        INTEGER     NOT NULL,
    -- Snapshot of the job payload at time of failure (job may change after DLQ entry is created).
    payload_snapshot     JSONB       NOT NULL,
    -- Replay tracking
    replayed             BOOLEAN     NOT NULL DEFAULT FALSE,
    replayed_at          TIMESTAMPTZ,
    replayed_by          UUID        REFERENCES users(id),
    replayed_execution_id UUID,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_dlq_job_id  ON dead_letter_jobs (job_id);
CREATE INDEX idx_dlq_replayed ON dead_letter_jobs (replayed, created_at DESC);

COMMENT ON TABLE  dead_letter_jobs              IS 'Stores terminal execution failures for operator inspection and replay.';
COMMENT ON COLUMN dead_letter_jobs.payload_snapshot IS 'Point-in-time copy of job payload; insulates DLQ record from subsequent job edits.';

-- ---- Worker Nodes ------------------------------------------------------------

CREATE TABLE worker_nodes (
    worker_id          VARCHAR(100) PRIMARY KEY,
    hostname           VARCHAR(255) NOT NULL,
    status             VARCHAR(20)  NOT NULL DEFAULT 'UP'
                                    CHECK (status IN ('UP','DRAINING','DOWN')),
    concurrency_limit  INTEGER      NOT NULL DEFAULT 10 CHECK (concurrency_limit > 0),
    active_executions  INTEGER      NOT NULL DEFAULT 0  CHECK (active_executions >= 0),
    supported_job_types JSONB       NOT NULL DEFAULT '[]',
    last_heartbeat_at  TIMESTAMPTZ,
    registered_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

COMMENT ON TABLE  worker_nodes            IS 'Registered worker node registry with heartbeat liveness tracking.';
COMMENT ON COLUMN worker_nodes.worker_id  IS 'Stable worker identifier (e.g. worker-local-1 or pod name). Set by the worker on startup.';

-- ---- Worker Heartbeats (historical) -----------------------------------------

CREATE TABLE worker_heartbeats (
    id                BIGSERIAL    PRIMARY KEY,
    worker_id         VARCHAR(100) NOT NULL REFERENCES worker_nodes(worker_id) ON DELETE CASCADE,
    active_executions INTEGER      NOT NULL DEFAULT 0,
    beat_at           TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_heartbeats_worker ON worker_heartbeats (worker_id, beat_at DESC);

COMMENT ON TABLE worker_heartbeats IS 'Historical heartbeat records emitted by worker nodes. Used for liveness analysis.';

-- ---- Audit Logs --------------------------------------------------------------

CREATE TABLE audit_logs (
    id            UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_user_id UUID         REFERENCES users(id),
    action        VARCHAR(100) NOT NULL,
    entity_type   VARCHAR(50)  NOT NULL,
    entity_id     VARCHAR(100),
    details       JSONB,
    ip_address    VARCHAR(45),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_audit_actor  ON audit_logs (actor_user_id, created_at DESC);
CREATE INDEX idx_audit_entity ON audit_logs (entity_type, entity_id, created_at DESC);

COMMENT ON TABLE audit_logs IS 'Immutable audit trail of administrative and lifecycle actions.';

-- ---- Idempotency Records -----------------------------------------------------
-- Used by the API layer to deduplicate client requests that arrive more than once.
-- Records expire after a configured TTL and are pruned by a cleanup scheduled task.

CREATE TABLE idempotency_records (
    idempotency_key VARCHAR(255) PRIMARY KEY,
    request_hash    VARCHAR(64)  NOT NULL,
    response_body   TEXT,
    http_status     INTEGER      NOT NULL,
    expires_at      TIMESTAMPTZ  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_idempotency_expires ON idempotency_records (expires_at);

COMMENT ON TABLE  idempotency_records             IS 'API-level request deduplication cache. Prevents duplicate mutations on network retries.';
COMMENT ON COLUMN idempotency_records.request_hash IS 'SHA-256 of method+path+body for detecting changed payloads on same idempotency key.';
