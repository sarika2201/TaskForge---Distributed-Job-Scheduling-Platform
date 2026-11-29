# TaskForge – Phased Development Roadmap

TaskForge is built incrementally from scratch. Each phase delivers working, tested, and documented functionality before moving to the next.

---

## Phase Overview

| Phase | Title | Core Deliverables | Exit Criteria |
| :---: | :--- | :--- | :--- |
| **Phase 0** | Requirement Analysis & System Architecture | Complete blueprint (`docs/*.md`), Mermaid diagrams, trade-offs | Architecture reviewed & approved |
| **Phase 1** | Project Bootstrap & Infrastructure Setup | Maven multi-module skeleton (`common`, `control-plane`, `worker`), Docker Compose (Postgres, Redis, Kafka KRaft), `.env.example`, Flyway baseline, `/actuator/health` | Containers start cleanly; Spring apps boot and connect to Postgres/Redis/Kafka |
| **Phase 2** | Security, RBAC & User Management | `users` & `audit_logs` migrations, Spring Security JWT auth, `/auth/**`, `/users/**`, RBAC enforcement, centralized `@RestControllerAdvice` error handling | Unit + integration tests pass for auth, JWT, and RBAC |
| **Phase 3** | Job Definition & Scheduling Core | `jobs` & `job_executions` migrations, Job CRUD + pause/resume/trigger APIs, Cron/Interval next-run calculation, `SKIP LOCKED` Scheduler loop | Multi-instance safe scheduling verified with Testcontainers |
| **Phase 4** | Transactional Outbox & Kafka Priority Dispatch | `outbox_events` migration, atomic DB+Outbox writes, Outbox Relay, 3 Kafka priority topics (`high`, `normal`, `low`), Worker consumer weighted fairness | End-to-end DB -> Outbox -> Kafka -> Worker dispatch verified |
| **Phase 5** | Worker Execution, Leases, Retries & DLQ | `JobHandler` registry (allow-listed handlers + SSRF-safe webhook), PostgreSQL leases + fencing tokens, Redis heartbeats, Lease Reaper, retries/backoff, `dead_letter_jobs` + replay API | Crash recovery, zombie-worker fencing, timeout, retry, and DLQ replay tests pass |
| **Phase 6** | React + TypeScript Frontend Dashboard | Vite + Tailwind CSS UI: Login, Dashboard Overview, Jobs Manager, Execution & Log Viewer, DLQ Replay Console, Worker Cluster Monitor | UI builds cleanly and integrates end-to-end with Control Plane |
| **Phase 7** | Observability, CI/CD & Production Polish | Custom Prometheus metrics, Grafana dashboards, GitHub Actions CI pipeline (build + Testcontainers suite), comprehensive documentation & final verification | Green CI pipeline, full local Docker stack with Grafana metrics |

---

## Guiding Rules Across All Phases
1. Every phase follows the 10-step workflow: inspect -> explain -> implement -> test -> fix -> update docs -> list files -> verify instructions -> note limitations -> stop for approval.
2. No fake implementations or skipped tests; Testcontainers verifies real PostgreSQL, Kafka, and Redis behavior.
3. No secrets committed to Git; `.env.example` stays synchronized with every new configuration variable.
