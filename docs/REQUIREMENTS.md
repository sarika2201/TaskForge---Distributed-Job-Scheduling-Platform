# TaskForge – Requirements Specification

## 1. Functional Requirements

### 1.1 Authentication & User Management (RBAC)
- **FR-01:** Users can register (default `OPERATOR` or configured initial role) and log in using email/username and password to receive a signed JWT access token and refresh token.
- **FR-02:** All API endpoints (except `/auth/login`, `/auth/register`, `/auth/refresh`, and health checks) must require authentication.
- **FR-03:** Role-Based Access Control (RBAC) enforces permissions across `ADMIN`, `OPERATOR`, and `VIEWER` roles.
- **FR-04:** `ADMIN` users can list users, update user roles, and enable/disable accounts.

### 1.2 Job Definition & Scheduling
- **FR-05:** Authorized users can create job definitions specifying:
  - `name`, `description`
  - `jobType` (must match a registered, allow-listed handler)
  - `payload` (validated JSON object)
  - `priority` (`HIGH`, `NORMAL`, `LOW`)
  - `scheduleType` (`ONCE`, `INTERVAL`, `CRON`)
  - `cronExpression` / `intervalSeconds` / `scheduledAt` and `timezone`
  - Retry policy (`maxRetries`, `backoffStrategy`, `initialRetryDelaySeconds`) and `timeoutSeconds`
  - Optional `idempotencyKey`
- **FR-06:** Authorized users can list, search, filter (by status, priority, job type), inspect, update, pause, resume, and cancel/archive jobs.
- **FR-07:** Authorized users can manually trigger an `ACTIVE` or `PAUSED` job (`POST /api/v1/jobs/{jobId}/trigger`) to enqueue an immediate execution.
- **FR-08:** The scheduler must evaluate due `ACTIVE` jobs and generate `job_executions` safely across multiple Control-Plane instances without duplicate scheduling.

### 1.3 Distributed Execution & Lifecycle Tracking
- **FR-09:** Job executions must be reliably published to the Kafka topic corresponding to their priority (`taskforge.jobs.high`, `taskforge.jobs.normal`, `taskforge.jobs.low`) via a Transactional Outbox.
- **FR-10:** Independent worker nodes consume execution messages, acquire an exclusive PostgreSQL lease before running, renew heartbeats while running, and persist execution outcomes (`SUCCEEDED`, `RETRY_SCHEDULED`, `DEAD_LETTERED`).
- **FR-11:** Workers must record structured per-attempt execution logs (`execution_logs`) viewable via API and UI.
- **FR-12:** Authorized users can request cancellation of `PENDING`, `QUEUED`, or `RETRY_SCHEDULED` executions (and cooperative cancellation for `RUNNING` executions).

### 1.4 Retries, Lease Recovery & Dead-Letter Queue (DLQ)
- **FR-13:** Failed or timed-out executions with remaining retry budget (`attemptCount < maxRetries`) must transition to `RETRY_SCHEDULED` with a calculated `nextRetryAt`.
- **FR-14:** A Lease Reaper process in the Control Plane must detect `RUNNING` executions whose `lease_expires_at` has passed (e.g., due to worker crash) and trigger retry or dead-letter handling.
- **FR-15:** Executions that exhaust all retries or encounter a non-retryable validation/handler error must transition to `DEAD_LETTERED` and create a record in `dead_letter_jobs`.
- **FR-16:** Authorized users can inspect DLQ records and manually replay a DLQ entry, creating a fresh `job_execution` with `triggerType = DLQ_REPLAY`.

### 1.5 Worker Monitoring, Audit & Dashboard
- **FR-17:** Workers must register themselves and emit periodic heartbeats so the Control Plane and UI display active/down workers and capacity utilization.
- **FR-18:** Critical mutating actions (job creation, pause, resume, cancel, DLQ replay, user role changes) must be recorded in `audit_logs`.
- **FR-19:** The React Web UI must provide views for Dashboard Overview, Jobs Management, Execution History & Logs, Dead-Letter Queue Replay, Worker Cluster Status, and Login/Profile.

---

## 2. User Roles & Permissions Matrix

| Capability / Action | `ADMIN` | `OPERATOR` | `VIEWER` |
| :--- | :---: | :---: | :---: |
| View dashboard metrics & system summary | Yes | Yes | Yes |
| View jobs, executions, and execution logs | Yes (All) | Yes (Own / Team-visible*) | Yes (Read-only) |
| Create & update jobs | Yes | Yes (Own jobs) | No |
| Pause, resume, trigger, cancel jobs | Yes (All) | Yes (Own jobs) | No |
| Cancel executions | Yes (All) | Yes (Own jobs) | No |
| View DLQ entries | Yes (All) | Yes (Own jobs) | Yes (Read-only) |
| Replay DLQ entries | Yes (All) | Yes (Own jobs) | No |
| View worker node status | Yes | Yes | Yes |
| View audit logs | Yes | No | No |
| Manage users, roles & account status | Yes | No | No |

> \* **Ownership Rule:** In Phase 1–6, `OPERATOR` users own the jobs they create (`jobs.created_by = user.id`). `ADMIN` users have unrestricted administrative access across all resources.

---

## 3. Non-Functional Requirements

### 3.1 Reliability & Data Consistency
- **NFR-01 (Source of Truth):** PostgreSQL is the authoritative store for all job definitions, schedules, execution states, outbox events, and DLQ records. Redis is never treated as durable state.
- **NFR-02 (At-Least-Once Dispatch, Effectively-Once State):** Transactional outbox guarantees at-least-once publishing to Kafka; atomic DB lease acquisition (`WHERE status = 'QUEUED'`) and fencing tokens prevent duplicate execution side effects in TaskForge state.
- **NFR-03 (Crash Recovery):** Crashed worker leases must be detected and reclaimed within a bounded recovery window (e.g., lease TTL 30s + reaper interval 10s = recovery within ~40s).

### 3.2 Performance & Scalability
- **NFR-04 (Horizontal Scaling):** Both Control-Plane instances (via `FOR UPDATE SKIP LOCKED`) and Worker nodes (via Kafka consumer groups + DB lease claims) must scale horizontally without manual sharding.
- **NFR-05 (API Latency):** Read APIs should respond within `< 200ms` (p95) under normal load; job creation/trigger APIs should respond within `< 300ms` (p95) since execution happens asynchronously.
- **NFR-06 (Non-Blocking Execution):** Control-Plane HTTP threads must never execute job payloads synchronously.

### 3.3 Security
- **NFR-07 (No Arbitrary Code Execution):** Workers execute only compiled, allow-listed `JobHandler` implementations. No `eval`, scripting engines, or shell execution (`ProcessBuilder` / `Runtime.exec`) of user input is permitted.
- **NFR-08 (SSRF Protection):** `HTTP_WEBHOOK` handlers must validate target URLs against private/loopback/metadata IP ranges (with explicit dev override flag disabled in production) and enforce response size and timeout limits.
- **NFR-09 (Secrets Management):** All credentials (DB, JWT signing key, Kafka/Redis auth) must come from environment variables with `.env.example` provided and zero hardcoded secrets in Git.
- **NFR-10 (Password & Token Security):** Passwords hashed using BCrypt (cost >= 10); JWTs signed with HMAC-SHA256 (or RSA) using strong secret keys and short access-token TTLs.

### 3.4 Maintainability & Observability
- **NFR-11 (Clean Layering):** Strict separation of `controller`, `service`, `repository`, `entity`, `dto`, `mapper`, `config`, and `exception` packages. Entities are never returned directly from controllers.
- **NFR-12 (Metrics & Tracing):** Expose Prometheus metrics (`/actuator/prometheus`) for scheduled jobs, outbox lag, Kafka consumption, execution duration, retries, DLQ count, and active worker leases.
- **NFR-13 (Testability):** Business logic verified with JUnit 5 + Mockito unit tests; persistence, outbox, Kafka, and lease recovery verified with Testcontainers integration tests.
