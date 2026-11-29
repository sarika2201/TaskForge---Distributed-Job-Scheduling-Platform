-- V4: Create job_executions and execution_logs tables

CREATE TABLE job_executions (
    id               UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id           UUID        NOT NULL REFERENCES jobs(id),
    -- Deduplication key: prevents the scheduler from creating duplicate executions
    -- for the same scheduled slot or the same user-supplied trigger key.
    idempotency_key  VARCHAR(160) NOT NULL UNIQUE,
    status           VARCHAR(25) NOT NULL DEFAULT 'SCHEDULED'
                                 CHECK (status IN ('SCHEDULED','QUEUED','RUNNING','COMPLETED',
                                                   'RETRY_WAITING','FAILED','DEAD_LETTER','CANCELLED')),
    priority         VARCHAR(10) NOT NULL CHECK (priority IN ('HIGH','NORMAL','LOW')),
    attempt_count    INTEGER     NOT NULL DEFAULT 0,
    max_retries      INTEGER     NOT NULL,
    trigger_type     VARCHAR(20) NOT NULL
                                 CHECK (trigger_type IN ('SCHEDULED','MANUAL','RETRY','DLQ_REPLAY')),
    -- Timestamps tracking the execution lifecycle
    scheduled_at     TIMESTAMPTZ NOT NULL,
    queued_at        TIMESTAMPTZ,
    started_at       TIMESTAMPTZ,
    completed_at     TIMESTAMPTZ,
    next_retry_at    TIMESTAMPTZ,
    -- Worker lease fields
    worker_id        VARCHAR(100),
    lease_expires_at TIMESTAMPTZ,
    -- Fencing token: monotonically incremented every time a lease is acquired or reclaimed.
    -- Workers must pass the current token when writing back state; stale (zombie) workers are rejected.
    fencing_token    BIGINT      NOT NULL DEFAULT 0,
    -- Outcome
    result_summary   JSONB,
    error_code       VARCHAR(64),
    error_message    TEXT,
    -- Optimistic locking
    version          BIGINT      NOT NULL DEFAULT 0,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Used by the scheduler's retry-dispatch query
CREATE INDEX idx_exec_retry_due
    ON job_executions (status, next_retry_at)
    WHERE status = 'RETRY_WAITING';

-- Used by the Lease Reaper to find crashed-worker executions
CREATE INDEX idx_exec_expired_leases
    ON job_executions (status, lease_expires_at)
    WHERE status = 'RUNNING';

CREATE INDEX idx_exec_job_created  ON job_executions (job_id, created_at DESC);
CREATE INDEX idx_exec_status_created ON job_executions (status, created_at DESC);
CREATE INDEX idx_exec_worker       ON job_executions (worker_id) WHERE worker_id IS NOT NULL;

COMMENT ON TABLE  job_executions               IS 'Each row is one execution attempt (or retry group) of a job.';
COMMENT ON COLUMN job_executions.fencing_token IS 'Incremented on every lease acquisition and reclaim. Prevents zombie workers from updating state.';
COMMENT ON COLUMN job_executions.version       IS 'Hibernate @Version field for optimistic locking.';

-- ---- Execution Logs -----------------------------------------------------------
-- Append-only structured log stream per execution attempt.

CREATE TABLE execution_logs (
    id              BIGSERIAL   PRIMARY KEY,
    execution_id    UUID        NOT NULL REFERENCES job_executions(id),
    attempt_number  INTEGER     NOT NULL,
    log_level       VARCHAR(10) NOT NULL CHECK (log_level IN ('INFO','WARN','ERROR')),
    message         TEXT        NOT NULL,
    metadata        JSONB,
    logged_at       TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_logs_exec_time ON execution_logs (execution_id, logged_at ASC);

COMMENT ON TABLE execution_logs IS 'Append-only structured log lines emitted by worker handlers per execution attempt.';
