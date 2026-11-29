# TaskForge – Distributed Job Scheduling Platform

## 1. Project Vision

**TaskForge** is a production-oriented distributed job scheduling and asynchronous task execution platform built from scratch using **Java 21**, **Spring Boot**, **PostgreSQL**, **Redis**, **Apache Kafka**, and **React + TypeScript**.

In real-world backend systems, applications frequently need to run background work reliably—sending notifications, calling partner webhooks, generating reports, or running periodic maintenance—without blocking user-facing API requests or losing jobs when servers restart or crash.

TaskForge solves this problem by separating **job scheduling and state tracking (Control Plane)** from **task execution (Worker Nodes)**, while using PostgreSQL as the single source of truth, a Transactional Outbox for reliable Kafka event delivery, and lease-based worker coordination for crash recovery.

---

## 2. Why TaskForge Exists (Core Problems Solved)

1. **Reliable Scheduled & One-Time Execution:** Supports immediate triggers, future one-time runs, fixed-interval schedules, and cron-based recurring jobs with timezone awareness.
2. **No Duplicate Scheduling Across Replicas:** Multiple Control-Plane instances can run concurrently without claiming the same due execution twice (`SELECT ... FOR UPDATE SKIP LOCKED`).
3. **Guaranteed DB-to-Kafka Consistency:** Uses the **Transactional Outbox Pattern** so a job execution is never committed to PostgreSQL without its corresponding Kafka dispatch event (and vice versa).
4. **Priority & Fairness:** Separates workloads into `HIGH`, `NORMAL`, and `LOW` Kafka priority topics while preventing lower-priority job starvation.
5. **Fault Tolerance & Crash Recovery:** Workers hold time-bounded leases and send heartbeats via Redis and PostgreSQL. If a worker crashes mid-execution, a Lease Reaper reclaims expired leases and schedules retries or moves exhausted runs to a Dead-Letter Queue (DLQ).
6. **Idempotency & Fencing:** At-least-once delivery is paired with atomic lease acquisition, fencing tokens, and idempotency keys so duplicate Kafka messages or stale ("zombie") workers cannot corrupt state.
7. **Operational Visibility:** Provides an authenticated React dashboard, execution logs, DLQ replay controls, and Prometheus + Grafana observability.

---

## 3. Target Audience & Use Cases

- **Backend & Platform Teams:** Reliable asynchronous job orchestration, webhook delivery, scheduled batch triggers, and failure replay.
- **Engineering Learning & Interviews:** Demonstrates practical distributed systems patterns without unnecessary microservice sprawl:
  - Transactional Outbox + Idempotent Consumer
  - Optimistic Locking & Fencing Tokens
  - `FOR UPDATE SKIP LOCKED` queue/schedule claiming
  - Lease-based failure detection & Dead-Letter handling
  - Observability with Prometheus & Grafana

---

## 4. High-Level Capabilities

| Capability | Description |
| :--- | :--- |
| **Job Management** | Create, configure, pause, resume, update, cancel, and manually trigger jobs via REST API or Web UI. |
| **Scheduling Modes** | `ONCE` (immediate or future timestamp), `INTERVAL` (every $N$ seconds), and `CRON` (with IANA timezone). |
| **Allow-Listed Handlers** | Safe, typed execution handlers (`HTTP_WEBHOOK`, `EMAIL_NOTIFICATION`, `DATA_SYNC`, `REPORT_GENERATION`, `SYSTEM_CLEANUP`, `NOOP_TEST`). **Arbitrary user code execution is strictly forbidden.** |
| **Priority Queuing** | `HIGH`, `NORMAL`, and `LOW` priority topics with weighted capacity and anti-starvation aging. |
| **Retries & DLQ** | Configurable `max_retries`, fixed/exponential backoff with jitter, and a replayable Dead-Letter Queue. |
| **Security & RBAC** | Stateless JWT authentication with `ADMIN`, `OPERATOR`, and `VIEWER` roles, input validation, and audit logging. |
| **Observability** | Structured execution logs, worker heartbeat monitoring, Prometheus metrics, and Grafana dashboards. |

---

## 5. Technology Stack Summary

- **Backend:** Java 21, Spring Boot, Spring Security, Spring Data JPA, Hibernate, Flyway (migrations), Maven
- **Data & Messaging:** PostgreSQL (source of truth), Apache Kafka (async dispatch), Redis (heartbeats, short-lived caching, rate limiting)
- **Frontend:** React, TypeScript, Vite, Tailwind CSS
- **Testing:** JUnit 5, Mockito, Testcontainers (PostgreSQL, Kafka, Redis)
- **Infrastructure & CI/CD:** Docker, Docker Compose, Prometheus, Grafana, GitHub Actions

---

## 6. Documentation Map

- [Requirements Specification](./REQUIREMENTS.md) – Functional, non-functional, security, and RBAC requirements.
- [System Architecture](./SYSTEM_ARCHITECTURE.md) – Component topology, Kafka priority design, Redis usage, and Mermaid diagrams.
- [Database Design](./DATABASE_DESIGN.md) – PostgreSQL schema, entity relationships, indexes, and concurrency locking.
- [API Design](./API_DESIGN.md) – REST endpoints, request/response contracts, validation, and error model.
- [Execution Flow & Lifecycle](./EXECUTION_FLOW.md) – Job/execution state machines, outbox flow, lease recovery, and retries.
- [Technical Decisions & Trade-offs](./TECHNICAL_DECISIONS.md) – Architectural rationale, alternatives rejected, and complexity review.
- [Development Roadmap](./DEVELOPMENT_ROADMAP.md) – Phased implementation plan from bootstrap to production polish.
