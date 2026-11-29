# TaskForge – Technical Decisions & Architecture Trade-Offs

This document records the major architectural choices for TaskForge, the simpler/alternative options considered, why each choice was made, and what complexity was intentionally avoided.

---

## 1. Key Technical Decisions

### TD-01: Two Deployable Backend Apps (Control Plane + Workers) Instead of Microservices
- **Decision:** Package the backend as a Maven multi-module repository with `taskforge-common`, `taskforge-control-plane` (REST API + Scheduler + Outbox Relay + Lease Reaper), and `taskforge-worker` (Kafka consumers + JobHandlers).
- **Alternatives Considered:**
  1. Single monolithic Spring Boot app doing both API and worker execution.
  2. Splitting into 5+ microservices (Auth Service, Job Service, Scheduler Service, Relay Service, Log Service, Worker Service).
- **Why This Choice:**
  - A pure monolith couples HTTP API availability to heavy background execution.
  - 5+ microservices create unnecessary network hops, distributed debugging overhead, and multi-repo/service boilerplate for no real benefit.
  - Separating **Control Plane** and **Workers** gives true horizontal worker scaling and fault isolation while keeping deployment simple (just 2 Java services + Postgres + Redis + Kafka).

### TD-02: PostgreSQL as Single Source of Truth (Over Redis-Only Queues)
- **Decision:** Store all job definitions, schedules, execution states, outbox events, and DLQ records in PostgreSQL; use Redis strictly for ephemeral heartbeats, short-TTL dashboard caching, and rate limiting.
- **Why This Choice:** Redis-only queues risk job loss on memory pressure/restart and lack relational ACID transactions across jobs, executions, logs, and audit trails. PostgreSQL guarantees durability and clean SQL querying for the dashboard.

### TD-03: Transactional Outbox Pattern (Over Dual Writes to DB and Kafka)
- **Decision:** Write `job_executions` and `outbox_events` in the same PostgreSQL transaction, then relay asynchronously to Kafka.
- **Problem Avoided:** If code commits to PostgreSQL and then calls `kafkaTemplate.send(...)`, a crash or network glitch between the two leaves a job stuck in `QUEUED` forever (ghost job). Conversely, sending to Kafka before committing the DB transaction causes workers to consume events for non-existent executions.
- **Trade-Off:** Adds a small polling delay (e.g., 200ms–500ms) in the Outbox Relay, which is negligible for a distributed job scheduler and avoids complex Debezium/CDC infrastructure.

### TD-04: PostgreSQL `FOR UPDATE SKIP LOCKED` + Fencing Tokens (Over ZooKeeper / Etcd / ShedLock)
- **Decision:** Use PostgreSQL `FOR UPDATE SKIP LOCKED` for multi-replica scheduling/outbox claiming, plus database `lease_expires_at` + monotonic `fencing_token` for worker leases.
- **Why This Choice:** Avoids adding ZooKeeper or etcd to the stack. `SKIP LOCKED` allows multiple Control-Plane replicas to work concurrently on disjoint batches rather than serializing behind a single global leader lock.

### TD-05: Three Kafka Priority Topics with Weighted Fairness (Over Single Topic or Separate Worker Clusters)
- **Decision:** Route jobs to `taskforge.jobs.high`, `taskforge.jobs.normal`, and `taskforge.jobs.low`, consumed by workers with weighted execution quotas (`5:3:2`), work-conserving slot borrowing, and wait-time aging promotion.
- **Trade-Off:** A single topic cannot prevent thousands of `LOW` jobs from head-of-line blocking `HIGH` jobs. Separate physical worker clusters per priority would waste idle hardware. Weighted quotas + aging on 3 topics within shared worker nodes achieve both isolation and high utilization.

### TD-06: Allow-Listed `JobHandler` Registry (Over Dynamic Script/Container Execution)
- **Decision:** Workers only execute strongly typed, compiled Java `JobHandler` implementations registered at startup (`HTTP_WEBHOOK`, `EMAIL_NOTIFICATION`, `DATA_SYNC`, `REPORT_GENERATION`, `SYSTEM_CLEANUP`, `NOOP_TEST`).
- **Why This Choice:** Executing arbitrary user-submitted code or shell commands creates severe Remote Code Execution (RCE) vulnerabilities and would require full container/microVM sandboxing (e.g., Firecracker/gVisor), which is out of scope and dangerous.

### TD-07: Polling Outbox Relay (Over Debezium CDC)
- **Decision:** Implement a lightweight Spring `@Scheduled` Outbox Relay querying `outbox_events` with `FOR UPDATE SKIP LOCKED`.
- **Trade-Off:** Debezium + Kafka Connect provides sub-50ms CDC streaming, but adds heavy operational containers and connector configuration. A transactional polling relay in Java is self-contained, testable with Testcontainers, easy to understand, and fast enough (sub-second dispatch).

---

## 2. Complexity Review (What Was Intentionally Excluded)

To keep TaskForge production-realistic yet clean and deliverable:
- **No Kubernetes / Istio / Service Mesh:** Docker Compose handles local and demo orchestration cleanly.
- **No ZooKeeper / Raft:** Kafka KRaft mode + PostgreSQL `SKIP LOCKED` eliminate external coordination clusters.
- **No Workflow DAG Engine (for now):** Jobs execute independently; DAG dependency chains are noted as a future extension rather than complicating Phase 1–7 core reliability.
- **No Multi-Tenant Billing or Sharded DB:** Single PostgreSQL schema with clear ownership (`created_by`) and partition-ready indexes.
