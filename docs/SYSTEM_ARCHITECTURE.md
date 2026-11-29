# TaskForge – System Architecture

## 1. Architectural Style

TaskForge uses a **two-component modular distributed architecture** rather than fragmented microservices:

1. **Control-Plane Service (`taskforge-control-plane`):**
   - Exposes REST APIs for the React UI and external API clients.
   - Owns job definitions, scheduling, transactional outbox relay, and stale lease recovery.
   - Multiple replicas can run safely behind a load balancer because scheduling, outbox polling, and lease reaping all use PostgreSQL row-level locking (`FOR UPDATE SKIP LOCKED`).
2. **Independent Worker Service (`taskforge-worker`):**
   - Stateless execution nodes that can be scaled independently based on job throughput.
   - Consume dispatch events from Kafka priority topics, acquire leases in PostgreSQL, emit heartbeats to Redis + PostgreSQL, and run allow-listed `JobHandler` beans.
3. **Shared Domain/Contract Module (`taskforge-common`):**
   - Shared enums (`JobPriority`, `ExecutionStatus`, `JobType`), Kafka event DTOs, and common utility constants to keep Control Plane and Workers strictly aligned without duplicating contracts.
4. **Frontend Application (`taskforge-ui`):**
   - React + TypeScript + Vite + Tailwind CSS SPA communicating solely with the Control-Plane REST API.

---

## 2. High-Level System Architecture Diagram

```mermaid
flowchart LR
    User["User / Client"] --> UI["React + TypeScript UI"]
    UI -->|"HTTPS / REST + JWT"| CP["Control-Plane API & Scheduler"]

    subgraph ControlPlane["Control-Plane Node(s)"]
        CP
        Sched["Scheduler Loop"]
        Outbox["Transactional Outbox Relay"]
        Reaper["Lease Reaper"]
    end

    CP -->|"ACID Writes / Queries"| PG[("PostgreSQL (Source of Truth)")]
    Sched -->|"FOR UPDATE SKIP LOCKED"| PG
    Outbox -->|"Poll & Mark Published"| PG
    Reaper -->|"Detect Expired Leases"| PG

    Outbox -->|"Publish Priority Events"| Kafka["Apache Kafka"]
    CP -->|"Rate Limit / Dashboard Cache / Worker Read"| Redis[("Redis")]

    subgraph KafkaTopics["Kafka Priority Topics"]
        T1["taskforge.jobs.high"]
        T2["taskforge.jobs.normal"]
        T3["taskforge.jobs.low"]
    end

    Kafka --- T1
    Kafka --- T2
    Kafka --- T3

    T1 --> W["Worker Node(s)"]
    T2 --> W
    T3 --> W

    W -->|"Acquire Lease / Update Status / Logs"| PG
    W -->|"TTL Heartbeats"| Redis
    W -->|"Execute Allow-Listed Handlers"| Ext["Webhooks / Email / Internal Tasks"]

    CP -.->|"Metrics"| Prom["Prometheus"]
    W -.->|"Metrics"| Prom
    Prom --> Graf["Grafana"]
```

---

## 3. Component Responsibilities

### 3.1 Control-Plane Service
- **API Layer:** Authentication (`/auth/**`), Job CRUD & triggers, Execution & Log queries, DLQ replay, Worker status, Audit logs.
- **Scheduler Engine:** Runs on a fixed tick (e.g., every 1–2 seconds). Atomically finds due `ACTIVE` jobs (`next_run_at <= NOW()`) and due `RETRY_SCHEDULED` executions (`next_retry_at <= NOW()`), creates/updates `job_executions`, computes the next `next_run_at` for `CRON`/`INTERVAL` jobs, and writes an `outbox_events` row in the **same database transaction**.
- **Outbox Relay:** Polls `outbox_events` (`status = 'PENDING'`), publishes events to the target Kafka topic keyed by `job_id` or `execution_id`, and marks rows `PUBLISHED`. On transient broker errors, applies exponential backoff on `outbox_events.next_attempt_at`.
- **Lease Reaper (Failure Watchdog):** Runs periodically (e.g., every 10 seconds). Finds `RUNNING` executions where `lease_expires_at < NOW()`. Transitions them to `RETRY_SCHEDULED` (if retries remain) or `DEAD_LETTERED` (if retries are exhausted) and increments `fencing_token` so any returning zombie worker cannot overwrite the state.

### 3.2 Independent Worker Service
- **Kafka Consumers:** Subscribe to `taskforge.jobs.high`, `taskforge.jobs.normal`, and `taskforge.jobs.low` using consumer groups (`taskforge-workers-high`, `taskforge-workers-normal`, `taskforge-workers-low` or a coordinated weighted dispatcher).
- **Lease Manager:** Before running any handler, attempts an atomic PostgreSQL update (`PENDING`/`QUEUED` -> `RUNNING`) setting `worker_id`, `lease_expires_at = NOW() + leaseDuration`, and incrementing `fencing_token`. While executing, a background lease-renewal task extends `lease_expires_at` every `leaseDuration / 3` (e.g., every 10s for a 30s lease).
- **Heartbeat Emitter:** Updates Redis key `taskforge:worker:{workerId}:heartbeat` with a short TTL (e.g., 15s) and periodically updates `worker_nodes.last_heartbeat_at` in PostgreSQL for historical cluster visibility.
- **Handler Registry:** Maps `JobType` enum values to Spring-managed `JobHandler` implementations. Strictly rejects unregistered types and enforces per-execution timeouts via `CompletableFuture` / `ExecutorService` + cancellation hooks.

---

## 4. Communication Between PostgreSQL, Redis, Kafka, and Workers

| Channel | Producer -> Consumer | Purpose | Guarantees |
| :--- | :--- | :--- | :--- |
| **Control Plane <-> PostgreSQL** | API / Scheduler / Relay / Reaper <-> DB | Authoritative state, ACID job+outbox writes, `SKIP LOCKED` claims | Strong consistency (ACID) |
| **Outbox Relay -> Kafka** | Control Plane -> Kafka Priority Topics | Asynchronous job dispatch decoupling scheduling from execution | At-least-once delivery |
| **Kafka -> Workers** | Kafka -> Worker Consumer Groups | Distribute execution notifications across worker pool | Consumer group load balancing + manual ack |
| **Workers <-> PostgreSQL** | Workers -> DB | Atomic lease acquisition, lease renewal, execution logs, final outcome (`fencing_token` guarded) | Optimistic concurrency + fencing |
| **Workers -> Redis** | Workers -> Redis | Fast ephemeral worker heartbeats (`SETEX`) and live active-count signals | Low-latency TTL liveness |
| **Control Plane <-> Redis** | API -> Redis | Read-through caching of dashboard summary metrics (short TTL, e.g. 5–10s) and API rate limiting | Best-effort cache; DB fallback |

---

## 5. Scheduling & Job Distribution Strategy

### 5.1 Safe Distributed Scheduling
If two Control-Plane replicas run simultaneously, naive polling (`SELECT ... WHERE next_run_at <= NOW()`) would cause both replicas to schedule the same job twice.
TaskForge prevents this using PostgreSQL row locking:
1. Begin transaction.
2. Select batch of due jobs:
   ```sql
   SELECT * FROM jobs
   WHERE status = 'ACTIVE' AND next_run_at <= NOW()
   ORDER BY next_run_at ASC
   LIMIT 50
   FOR UPDATE SKIP LOCKED;
   ```
3. For each locked job:
   - Insert `job_executions` (`status = 'QUEUED'`, deterministic `idempotency_key` for scheduled slot e.g. `job:{jobId}:slot:{epochSeconds}`).
   - Insert `outbox_events` (`topic = taskforge.jobs.<priority>`).
   - Advance `jobs.next_run_at` (for `CRON`/`INTERVAL`) or mark `jobs.status = 'COMPLETED'` (for `ONCE` once created—or update `last_scheduled_at`).
4. Commit transaction. Any other Control-Plane replica skips the locked rows and picks up the remaining rows cleanly.

### 5.2 Priority & Fairness Strategy (Kafka Topics)
TaskForge uses three Kafka topics:
- `taskforge.jobs.high` (6 partitions)
- `taskforge.jobs.normal` (6 partitions)
- `taskforge.jobs.low` (3 partitions)

**How Priority and Anti-Starvation Work Together:**
1. **Weighted Capacity Allocation inside Workers:**
   Each worker has a bounded execution pool (e.g., 10 concurrent slots) controlled by a weighted dispatch policy across its three topic consumers (`HIGH : NORMAL : LOW = 5 : 3 : 2` quota ratios):
   - Dedicated reserved capacity ensures `HIGH` jobs are picked up immediately even if `LOW` queues are deep.
   - Minimum guaranteed share (`NORMAL` >= 30%, `LOW` >= 20% when work exists) prevents `HIGH` floods from completely starving lower priorities.
   - **Work-Conserving Behavior:** If `HIGH` and `NORMAL` queues are empty, `LOW` jobs can borrow idle slots up to the worker's concurrency limit.
2. **Wait-Time Aging Promotion (Anti-Starvation Safeguard):**
   If a `LOW` execution sits in `QUEUED` longer than a configurable aging threshold (e.g., `5 minutes`) without being claimed, a periodic aging check in the Control Plane can re-emit/promote its dispatch priority to `NORMAL` so no job waits indefinitely.
3. **Manual Offset Acknowledgment:**
   Workers use `AckMode.MANUAL_IMMEDIATE` (commit Kafka offset only after the job is either claimed+completed/failed or proven already claimed/cancelled in PostgreSQL), ensuring worker crashes mid-processing do not silently lose messages.

---

## 6. Security & Scalability Summary

- **Security:**
  - Stateless JWT authentication + BCrypt passwords.
  - Strict RBAC (`ADMIN`, `OPERATOR`, `VIEWER`) + resource ownership checks.
  - Allow-listed `JobHandler` registry only; zero dynamic code/script execution.
  - SSRF protection on `HTTP_WEBHOOK` targets (block private/loopback/link-local CIDRs in non-dev environments).
  - Centralized Bean Validation (`@Valid`) and sanitized error responses (never leak stack traces).
- **Scalability:**
  - **Control Plane:** Stateless HTTP tier + `SKIP LOCKED` scheduler/outbox/reaper scales horizontally.
  - **Workers:** Scale by adding replicas up to the partition count per topic (`6` partitions on `high`/`normal`, easily configurable).
  - **PostgreSQL:** Partition-friendly indexes on `(status, next_run_at)` and `(status, lease_expires_at)`; execution log retention policies can prune old logs cleanly in future phases.
