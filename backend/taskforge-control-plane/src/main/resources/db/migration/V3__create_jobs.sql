-- V3: Create jobs table
-- Stores job definitions including schedule config (embedded), retry policy (embedded), and payload.
-- Schedule fields (schedule_type, cron_expression, interval_seconds, timezone, next_run_at)
-- and retry fields (max_retries, backoff_strategy, initial_retry_delay_seconds, timeout_seconds)
-- are stored directly on jobs to avoid a 1-to-1 join on every scheduler tick.

CREATE TABLE jobs (
    id                           UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    name                         VARCHAR(150) NOT NULL,
    description                  TEXT,
    job_type                     VARCHAR(50)  NOT NULL,
    payload                      JSONB        NOT NULL DEFAULT '{}',
    priority                     VARCHAR(10)  NOT NULL DEFAULT 'NORMAL'
                                              CHECK (priority IN ('HIGH','NORMAL','LOW')),
    -- Schedule (embedded)
    schedule_type                VARCHAR(20)  NOT NULL
                                              CHECK (schedule_type IN ('ONCE','INTERVAL','CRON')),
    cron_expression              VARCHAR(100),
    interval_seconds             INTEGER      CHECK (interval_seconds > 0),
    timezone                     VARCHAR(64)  NOT NULL DEFAULT 'UTC',
    next_run_at                  TIMESTAMPTZ,
    -- Job lifecycle status
    status                       VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE'
                                              CHECK (status IN ('ACTIVE','PAUSED','COMPLETED','CANCELLED','ARCHIVED')),
    -- Retry policy (embedded)
    max_retries                  INTEGER      NOT NULL DEFAULT 3  CHECK (max_retries >= 0),
    backoff_strategy             VARCHAR(30)  NOT NULL DEFAULT 'EXPONENTIAL_JITTER'
                                              CHECK (backoff_strategy IN ('FIXED','EXPONENTIAL','EXPONENTIAL_JITTER')),
    initial_retry_delay_seconds  INTEGER      NOT NULL DEFAULT 10 CHECK (initial_retry_delay_seconds > 0),
    timeout_seconds              INTEGER      NOT NULL DEFAULT 60  CHECK (timeout_seconds > 0),
    -- Idempotency and ownership
    idempotency_key              VARCHAR(128),
    created_by                   UUID         NOT NULL REFERENCES users(id),
    -- Optimistic locking
    version                      BIGINT       NOT NULL DEFAULT 0,
    created_at                   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at                   TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- Partial index used by the scheduler poll query (only active jobs with a due next_run_at)
CREATE INDEX idx_jobs_due_schedule
    ON jobs (status, next_run_at)
    WHERE status = 'ACTIVE';

-- Prevents duplicate client-side idempotency keys per user
CREATE UNIQUE INDEX uq_jobs_creator_idempotency
    ON jobs (created_by, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX idx_jobs_status      ON jobs (status);
CREATE INDEX idx_jobs_created_by  ON jobs (created_by);
CREATE INDEX idx_jobs_job_type    ON jobs (job_type);

COMMENT ON TABLE  jobs                 IS 'Job definitions: schedule config, retry policy, and handler payload.';
COMMENT ON COLUMN jobs.payload         IS 'Handler-specific configuration as JSONB (e.g. URL and headers for HTTP_WEBHOOK).';
COMMENT ON COLUMN jobs.version         IS 'Hibernate @Version field for optimistic locking.';
COMMENT ON COLUMN jobs.idempotency_key IS 'Optional client-supplied deduplication key scoped to the creating user.';
