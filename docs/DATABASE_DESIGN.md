# TaskForge – Database Design

## 1. Design Principles

1. **PostgreSQL is the Single Source of Truth:** All job configurations, schedules, execution attempts, transactional outbox events, DLQ items, and audit trails live in PostgreSQL.
2. **Schema Migrations via Flyway:** All tables and indexes are versioned under `db/migration/V*.sql` (no `ddl-auto=update` in production).
3. **Concurrency Safety:** Uses `FOR UPDATE SKIP LOCKED` for distributed claiming and integer `version` / `fencing_token` columns for optimistic locking and stale-worker protection.
4. **JSONB for Flexible Yet Validated Metadata:** Handler payloads (`jobs.payload`), execution results, and outbox payloads use PostgreSQL `JSONB`, while relational columns remain strongly typed and indexed.

---

## 2. Entity-Relationship Diagram (ERD)

```mermaid
erDiagram
    USERS ||--o{ JOBS : creates
    USERS ||--o{ AUDIT_LOGS : performs
    USERS ||--o{ DEAD_LETTER_JOBS : replays

    JOBS ||--o{ JOB_EXECUTIONS : triggers
    JOBS ||--o{ DEAD_LETTER_JOBS : archives

    JOB_EXECUTIONS ||--o{ EXECUTION_LOGS : produces
    JOB_EXECUTIONS ||--o| DEAD_LETTER_JOBS : escalates_to
    JOB_EXECUTIONS ||--o{ OUTBOX_EVENTS : emits

    USERS {
        uuid id PK
        varchar username UK
        varchar email UK
        varchar password_hash
        varchar role
        boolean enabled
        timestamptz created_at
        timestamptz updated_at
    }

    JOBS {
        uuid id PK
        varchar name
        text description
        varchar job_type
        jsonb payload
        varchar priority
        varchar schedule_type
        varchar cron_expression
        integer interval_seconds
        varchar timezone
        timestamptz next_run_at
        varchar status
        integer max_retries
        varchar backoff_strategy
        integer initial_retry_delay_seconds
        integer timeout_seconds
        varchar idempotency_key
        uuid created_by FK
        bigint version
        timestamptz created_at
        timestamptz updated_at
    }

    JOB_EXECUTIONS {
        uuid id PK
        uuid job_id FK
        varchar idempotency_key UK
        varchar status
        varchar priority
        integer attempt_count
        integer max_retries
        varchar trigger_type
        timestamptz scheduled_at
        timestamptz queued_at
        timestamptz started_at
        timestamptz completed_at
        timestamptz next_retry_at
        varchar worker_id
        timestamptz lease_expires_at
        bigint fencing_token
        jsonb result_summary
        varchar error_code
        text error_message
        bigint version
        timestamptz created_at
        timestamptz updated_at
    }

    EXECUTION_LOGS {
        bigserial id PK
        uuid execution_id FK
        integer attempt_number
        varchar log_level
        text message
        jsonb metadata
        timestamptz logged_at
    }

    OUTBOX_EVENTS {
        uuid id PK
        varchar aggregate_type
        uuid aggregate_id
        varchar event_type
        varchar topic
        varchar partition_key
        jsonb payload
        varchar status
        integer retry_count
        timestamptz next_attempt_at
        timestamptz published_at
        timestamptz created_at
    }

    DEAD_LETTER_JOBS {
        uuid id PK
        uuid execution_id UK
        uuid job_id FK
        text failure_reason
        varchar last_error_code
        integer attempt_count
        jsonb payload_snapshot
        boolean replayed
        timestamptz replayed_at
        uuid replayed_by FK
        uuid replayed_execution_id
        timestamptz created_at
    }

    WORKER_NODES {
        varchar worker_id PK
        varchar hostname
        varchar status
        integer concurrency_limit
        integer active_executions
        jsonb supported_job_types
        timestamptz last_heartbeat_at
        timestamptz registered_at
    }

    AUDIT_LOGS {
        uuid id PK
        uuid actor_user_id FK
        varchar action
        varchar entity_type
        varchar entity_id
        jsonb details
        varchar ip_address
        timestamptz created_at
    }
```

---

## 3. Detailed Table Specifications

### 3.1 `users`
Stores authenticated platform accounts.
- `id` (`UUID`, PK)
- `username` (`VARCHAR(64)`, NOT NULL, UNIQUE)
- `email` (`VARCHAR(255)`, NOT NULL, UNIQUE)
- `password_hash` (`VARCHAR(255)`, NOT NULL)
- `role` (`VARCHAR(20)`, NOT NULL: `ADMIN` | `OPERATOR` | `VIEWER`)
- `enabled` (`BOOLEAN`, NOT NULL, DEFAULT `true`)
- `created_at`, `updated_at` (`TIMESTAMPTZ`, NOT NULL)

### 3.2 `jobs`
Stores job definitions and scheduling configuration.
- `id` (`UUID`, PK)
- `name` (`VARCHAR(150)`, NOT NULL)
- `description` (`TEXT`)
- `job_type` (`VARCHAR(50)`, NOT NULL: e.g., `HTTP_WEBHOOK`, `EMAIL_NOTIFICATION`, `DATA_SYNC`, `REPORT_GENERATION`, `SYSTEM_CLEANUP`, `NOOP_TEST`)
- `payload` (`JSONB`, NOT NULL, DEFAULT `'{}'`)
- `priority` (`VARCHAR(10)`, NOT NULL: `HIGH` | `NORMAL` | `LOW`)
- `schedule_type` (`VARCHAR(20)`, NOT NULL: `ONCE` | `INTERVAL` | `CRON`)
- `cron_expression` (`VARCHAR(100)`, NULLABLE)
- `interval_seconds` (`INTEGER`, NULLABLE, CHECK `> 0`)
- `timezone` (`VARCHAR(64)`, NOT NULL, DEFAULT `'UTC'`)
- `next_run_at` (`TIMESTAMPTZ`, NULLABLE)
- `status` (`VARCHAR(20)`, NOT NULL: `ACTIVE` | `PAUSED` | `COMPLETED` | `CANCELLED` | `ARCHIVED`)
- `max_retries` (`INTEGER`, NOT NULL, DEFAULT `3`)
- `backoff_strategy` (`VARCHAR(30)`, NOT NULL, DEFAULT `'EXPONENTIAL_JITTER'`)
- `initial_retry_delay_seconds` (`INTEGER`, NOT NULL, DEFAULT `10`)
- `timeout_seconds` (`INTEGER`, NOT NULL, DEFAULT `60`)
- `idempotency_key` (`VARCHAR(128)`, NULLABLE)
- `created_by` (`UUID`, FK -> `users.id`, NOT NULL)
- `version` (`BIGINT`, NOT NULL, DEFAULT `0`)
- `created_at`, `updated_at` (`TIMESTAMPTZ`, NOT NULL)

**Key Indexes:**
- `idx_jobs_due_schedule` ON `jobs (status, next_run_at)` WHERE `status = 'ACTIVE'` (partial index for ultra-fast scheduler scans)
- `uq_jobs_creator_idempotency` UNIQUE ON `(created_by, idempotency_key)` WHERE `idempotency_key IS NOT NULL`

### 3.3 `job_executions`
Represents each logical execution run of a job (including its retry attempts).
- `id` (`UUID`, PK)
- `job_id` (`UUID`, FK -> `jobs.id`, NOT NULL)
- `idempotency_key` (`VARCHAR(160)`, NOT NULL, UNIQUE) — prevents duplicate creation for the same scheduled slot or manual trigger key.
- `status` (`VARCHAR(25)`, NOT NULL: `PENDING` | `QUEUED` | `RUNNING` | `SUCCEEDED` | `RETRY_SCHEDULED` | `DEAD_LETTERED` | `CANCELLED`)
- `priority` (`VARCHAR(10)`, NOT NULL: `HIGH` | `NORMAL` | `LOW`)
- `attempt_count` (`INTEGER`, NOT NULL, DEFAULT `0`)
- `max_retries` (`INTEGER`, NOT NULL)
- `trigger_type` (`VARCHAR(20)`, NOT NULL: `SCHEDULED` | `MANUAL` | `RETRY` | `DLQ_REPLAY`)
- `scheduled_at` (`TIMESTAMPTZ`, NOT NULL)
- `queued_at` (`TIMESTAMPTZ`)
- `started_at` (`TIMESTAMPTZ`)
- `completed_at` (`TIMESTAMPTZ`)
- `next_retry_at` (`TIMESTAMPTZ`)
- `worker_id` (`VARCHAR(100)`)
- `lease_expires_at` (`TIMESTAMPTZ`)
- `fencing_token` (`BIGINT`, NOT NULL, DEFAULT `0`)
- `result_summary` (`JSONB`)
- `error_code` (`VARCHAR(64)`)
- `error_message` (`TEXT`)
- `version` (`BIGINT`, NOT NULL, DEFAULT `0`)
- `created_at`, `updated_at` (`TIMESTAMPTZ`, NOT NULL)

**Key Indexes:**
- `idx_exec_job_created` ON `job_executions (job_id, created_at DESC)`
- `idx_exec_retry_due` ON `job_executions (status, next_retry_at)` WHERE `status = 'RETRY_SCHEDULED'`
- `idx_exec_expired_leases` ON `job_executions (status, lease_expires_at)` WHERE `status = 'RUNNING'`
- `idx_exec_status_created` ON `job_executions (status, created_at DESC)`

### 3.4 `execution_logs`
Append-only log stream per execution attempt.
- `id` (`BIGSERIAL`, PK)
- `execution_id` (`UUID`, FK -> `job_executions.id`, NOT NULL)
- `attempt_number` (`INTEGER`, NOT NULL)
- `log_level` (`VARCHAR(10)`, NOT NULL: `INFO` | `WARN` | `ERROR`)
- `message` (`TEXT`, NOT NULL)
- `metadata` (`JSONB`)
- `logged_at` (`TIMESTAMPTZ`, NOT NULL, DEFAULT `NOW()`)

**Key Index:**
- `idx_logs_exec_time` ON `execution_logs (execution_id, logged_at ASC)`

### 3.5 `outbox_events`
Transactional outbox bridging PostgreSQL writes and Kafka publishing.
- `id` (`UUID`, PK)
- `aggregate_type` (`VARCHAR(50)`, NOT NULL)
- `aggregate_id` (`UUID`, NOT NULL)
- `event_type` (`VARCHAR(60)`, NOT NULL)
- `topic` (`VARCHAR(100)`, NOT NULL)
- `partition_key` (`VARCHAR(100)`, NOT NULL)
- `payload` (`JSONB`, NOT NULL)
- `status` (`VARCHAR(20)`, NOT NULL: `PENDING` | `PUBLISHED` | `FAILED`)
- `retry_count` (`INTEGER`, NOT NULL, DEFAULT `0`)
- `next_attempt_at` (`TIMESTAMPTZ`, NOT NULL, DEFAULT `NOW()`)
- `published_at` (`TIMESTAMPTZ`)
- `created_at` (`TIMESTAMPTZ`, NOT NULL)

**Key Index:**
- `idx_outbox_pending` ON `outbox_events (status, next_attempt_at, created_at)` WHERE `status = 'PENDING'`

### 3.6 `dead_letter_jobs`
Stores terminal failures for inspection and replay.
- `id` (`UUID`, PK)
- `execution_id` (`UUID`, FK -> `job_executions.id`, UNIQUE, NOT NULL)
- `job_id` (`UUID`, FK -> `jobs.id`, NOT NULL)
- `failure_reason` (`TEXT`, NOT NULL)
- `last_error_code` (`VARCHAR(64)`)
- `attempt_count` (`INTEGER`, NOT NULL)
- `payload_snapshot` (`JSONB`, NOT NULL)
- `replayed` (`BOOLEAN`, NOT NULL, DEFAULT `false`)
- `replayed_at` (`TIMESTAMPTZ`)
- `replayed_by` (`UUID`, FK -> `users.id`)
- `replayed_execution_id` (`UUID`)
- `created_at` (`TIMESTAMPTZ`, NOT NULL)

### 3.7 `worker_nodes` & `audit_logs`
- `worker_nodes`: Tracks registered worker IDs, hostnames, status (`UP`, `DRAINING`, `DOWN`), concurrency limits, active execution counts, supported job types, and `last_heartbeat_at`.
- `audit_logs`: Records actor user ID, action type, target entity type/ID, JSON diff/details, IP address, and timestamp for compliance and debugging.

---

## 4. Schema Trade-Off Note

- **Schedule fields stored directly on `jobs` vs. separate `job_schedules` table:** Because each TaskForge job has exactly one schedule (`ONCE`, `INTERVAL`, or `CRON`), embedding `schedule_type`, `cron_expression`, `interval_seconds`, `timezone`, and `next_run_at` on `jobs` removes an unnecessary 1:1 join on every scheduler tick and API read. If multiple schedules per job are ever needed later, extracting `job_schedules` is a straightforward migration.
