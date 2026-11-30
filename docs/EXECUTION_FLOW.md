# TaskForge – Execution Flow & Lifecycle Design

## 1. Job Definition Lifecycle (`jobs.status`)

A **Job Definition** describes *what* should run and *when* it should run.

```mermaid
stateDiagram-v2
    [*] --> ACTIVE : "Create job"
    ACTIVE --> PAUSED : "Pause"
    PAUSED --> ACTIVE : "Resume (recompute next_run_at)"
    ACTIVE --> COMPLETED : "ONCE schedule dispatched / finite schedule ended"
    ACTIVE --> CANCELLED : "Cancel"
    PAUSED --> CANCELLED : "Cancel"
    COMPLETED --> ARCHIVED : "Archive"
    CANCELLED --> ARCHIVED : "Archive"
```

- **`ACTIVE`:** Eligible for scheduler polling when `next_run_at <= NOW()`.
- **`PAUSED`:** Skipped by the scheduler; existing in-flight executions finish normally, and manual triggers can be rejected or allowed only after resume (or explicitly allowed via policy—TaskForge blocks scheduled runs while paused and allows explicit manual `trigger` only when `ACTIVE` to keep behavior predictable).
- **`COMPLETED`:** Reached automatically after a `ONCE` job is dispatched (or finite schedule finishes).
- **`CANCELLED`:** Terminal stop for scheduling; pending/queued executions for that job can also be cancelled.
- **`ARCHIVED`:** Read-only historical retention state.

---

## 2. Job Execution Lifecycle (`job_executions.status`)

A **Job Execution** represents a concrete execution instance and its retry attempts.

```mermaid
stateDiagram-v2
    [*] --> PENDING : "Created for future / manual run"
    PENDING --> QUEUED : "Scheduler claims + writes Outbox event"
    QUEUED --> RUNNING : "Worker acquires DB lease (fencing_token++)"
    RUNNING --> SUCCEEDED : "Handler succeeds (matching fencing_token)"
    RUNNING --> RETRY_SCHEDULED : "Handler fails / times out / lease expired (attempt < max_retries)"
    RUNNING --> DEAD_LETTERED : "Retries exhausted or non-retryable error"
    RETRY_SCHEDULED --> QUEUED : "Scheduler claims due retry + writes Outbox event"
    PENDING --> CANCELLED : "User cancels"
    QUEUED --> CANCELLED : "User cancels"
    RETRY_SCHEDULED --> CANCELLED : "User cancels"
    SUCCEEDED --> [*]
    DEAD_LETTERED --> [*]
    CANCELLED --> [*]
```

### Valid State Transition Rules
All transitions are validated in a dedicated `ExecutionStateMachine` domain validator and enforced atomically in PostgreSQL:
- `PENDING` -> `QUEUED`, `CANCELLED`
- `QUEUED` -> `RUNNING`, `CANCELLED`
- `RUNNING` -> `SUCCEEDED`, `RETRY_SCHEDULED`, `DEAD_LETTERED` (only if `fencing_token` matches current lease holder or Lease Reaper)
- `RETRY_SCHEDULED` -> `QUEUED`, `CANCELLED`
- `SUCCEEDED`, `DEAD_LETTERED`, `CANCELLED` -> terminal (no outgoing transitions; DLQ replay creates a **new** `job_executions` row).

---

## 3. End-to-End Execution & Transactional Outbox Flow

```mermaid
sequenceDiagram
    participant API as "Control-Plane API / Scheduler"
    participant PG as "PostgreSQL (Source of Truth)"
    participant Relay as "Outbox Relay"
    participant Kafka as "Kafka Priority Topic"
    participant Worker as "Worker Node"
    participant Redis as "Redis"

    API->>PG: "BEGIN TX: Insert/Update job_executions (QUEUED) + Insert outbox_events (PENDING)"
    PG-->>API: "COMMIT"

    loop "Outbox Poll (SKIP LOCKED)"
        Relay->>PG: "Fetch PENDING outbox_events"
        Relay->>Kafka: "Publish ExecutionDispatchedEvent (high/normal/low)"
        Kafka-->>Relay: "Ack"
        Relay->>PG: "Mark outbox_events PUBLISHED"
    end

    Kafka-->>Worker: "Deliver ExecutionDispatchedEvent (at-least-once)"
    Worker->>PG: "Atomic lease claim: UPDATE job_executions SET status='RUNNING', worker_id=?, lease_expires_at=?, fencing_token=fencing_token+1 WHERE id=? AND status='QUEUED'"

    alt "0 rows updated (duplicate delivery or cancelled)"
        PG-->>Worker: "0 rows"
        Worker-->>Kafka: "Ack & skip"
    else "1 row updated (lease acquired)"
        PG-->>Worker: "Lease granted (fencing_token = N)"
        loop "While handler runs"
            Worker->>Redis: "SETEX worker heartbeat TTL"
            Worker->>PG: "Extend lease_expires_at WHERE id=? AND fencing_token=N"
        end
        Worker->>Worker: "Run allow-listed JobHandler with timeout"
        Worker->>PG: "Update status=SUCCEEDED (or RETRY_SCHEDULED / DEAD_LETTERED) WHERE id=? AND status='RUNNING' AND fencing_token=N"
        Worker-->>Kafka: "Manual Ack offset"
    end
```

---

## 4. Crash Recovery, Lease Reaper & Fencing Tokens

```mermaid
sequenceDiagram
    participant W1 as "Worker 1 (Crashes / GC Pause)"
    participant PG as "PostgreSQL"
    participant Reaper as "Control-Plane Lease Reaper"
    participant W2 as "Worker 2"

    W1->>PG: "Claim execution -> status=RUNNING, fencing_token=1, lease_expires_at=T+30s"
    Note over W1: "Worker 1 crashes or freezes past T+30s"
    Reaper->>PG: "Scan RUNNING WHERE lease_expires_at < NOW()"
    Reaper->>PG: "UPDATE status=RETRY_SCHEDULED, fencing_token=2, worker_id=NULL WHERE id=? AND status='RUNNING' AND fencing_token=1"
    Note over PG: "Scheduler re-queues -> Worker 2 claims -> status=RUNNING, fencing_token=3"
    W1-->>PG: "Zombie W1 wakes up and tries UPDATE ... WHERE fencing_token=1"
    PG-->>W1: "0 rows updated (REJECTED safely)"
    W2->>PG: "Completes work -> UPDATE status=SUCCEEDED WHERE fencing_token=3"
    PG-->>W2: "1 row updated (COMMITTED)"
```

---

## 5. Retry, Backoff, Timeout & Idempotency Mechanisms

### 5.1 Retry & Backoff Strategies
When an execution fails with a retryable error or times out (`attemptCount < maxRetries`):
1. `attemptCount` increments.
2. `nextRetryAt` is computed based on `jobs.backoff_strategy`:
   - `FIXED`: `delay = initialDelay`
   - `EXPONENTIAL`: `delay = initialDelay * 2^(attemptCount - 1)` (capped at `maxRetryDelay`, e.g., 1 hour)
   - `EXPONENTIAL_JITTER` (default): `exponentialDelay * random(0.75, 1.25)` to prevent thundering-herd retry spikes.
3. Execution moves to `RETRY_SCHEDULED` until Scheduler claims it after `nextRetryAt`.
4. If `attemptCount >= maxRetries` or error is classified non-retryable (e.g., `INVALID_PAYLOAD`), execution transitions directly to `DEAD_LETTERED` and writes a row to `dead_letter_jobs` in the same transaction.

### 5.2 Timeout Enforcement
- Each job defines `timeoutSeconds` (bounded, e.g., `5s` to `3600s`).
- Workers wrap `JobHandler.execute(...)` with a deadline/future timeout (`CompletableFuture` or virtual-thread/executor cancellation).
- On timeout, the worker interrupts execution, logs `EXECUTION_TIMED_OUT`, and triggers retry or dead-letter transition.

### 5.3 Multi-Layer Idempotency
1. **API Level:** `POST /jobs` and `POST /jobs/{id}/trigger` accept an `idempotencyKey`. Duplicate requests return the existing resource or `409 Conflict` consistently without creating duplicate runs.
2. **Scheduler Slot Level:** Scheduled executions use deterministic keys (`sched:{jobId}:{scheduledEpochSeconds}`) enforced by a `UNIQUE` constraint on `job_executions.idempotency_key`.
3. **Kafka Consumer Level:** Duplicate Kafka deliveries hit the atomic queued/expired-lease claim in PostgreSQL; fencing tokens reject stale workers.
4. **External Side-Effect Level:** Outgoing handlers (e.g., `HTTP_WEBHOOK`) forward `X-TaskForge-Idempotency-Key: <executionId>:<logicalAttemptGroup>` so downstream receivers can deduplicate network retries too.
# Kafka delivery and priority fairness

The scheduler creates the execution row and its `PENDING` outbox event in the same PostgreSQL
transaction. The control plane's outbox relay publishes the serialized event to one of
`taskforge.jobs.high`, `taskforge.jobs.normal`, or `taskforge.jobs.low`, keyed by job ID. It marks
an event `PUBLISHED` only after Kafka acknowledges it. A publish timeout or broker outage leaves
the event pending with exponential backoff; a process crash after Kafka accepted a record but
before PostgreSQL recorded `PUBLISHED` can redeliver it, so workers deduplicate by execution ID.
Relay claims are committed before network I/O and carry an expiry; a restarted relay recovers
expired claims without holding database locks while Kafka is unavailable.

The three topics preserve priority separation. Each worker process keeps a dedicated consumer
for each tier, so a continuous high-priority backlog cannot occupy the low-priority consumer.
This reserved per-tier capacity prevents low-priority starvation; each tier can also be scaled
independently by adding replicas to its consumer group. When resources are constrained, deploy
at least one consumer slot for every tier before adding extra high-priority capacity.

Worker consumers use manual acknowledgments with auto-commit disabled. A record is acknowledged
only after its execution row has been claimed and an outcome has been stored. Transient consumer
errors are forwarded through bounded exponential retry topics; exhausted messages are retained in
the matching `.DLT` topic for review. Database claims update only queued or expired-lease
executions and increase the fencing token, so duplicate or stale deliveries cannot overwrite a
newer worker's result. If a worker stops after claiming an event but before acknowledgment, Kafka
redelivers it; the worker acknowledges the duplicate while the database lease is active, then the
scheduler reclaims the expired lease and creates a new outbox dispatch.
