# TaskForge – Phased Development Roadmap

Each phase delivers working, tested, and documented functionality before the next begins.

| Phase | Title | Core Deliverables | Exit Criteria |
| :---: | :--- | :--- | :--- |
| **Phase 0** | Requirement Analysis & System Architecture | Approved system blueprint, API and database designs, technical decisions | Architecture reviewed |
| **Phase 1** | Project Bootstrap & Infrastructure Setup | Maven modules, Docker Compose, PostgreSQL, Redis, Kafka, Flyway baseline, health endpoints | Services start and connect to infrastructure |
| **Phase 2** | Database Architecture & Persistence | PostgreSQL schema, JPA entities and repositories, Flyway migrations, sample data | Persistence tests pass against PostgreSQL |
| **Phase 3** | Authentication & Authorization | User registration/login, BCrypt, HS256 JWT access tokens, rotating refresh tokens, session revocation, `ADMIN`/`USER` RBAC | Auth, JWT, validation, and RBAC tests pass |
| **Phase 4** | Job Definition & Scheduling Core | Job APIs, schedule calculation, safe multi-instance dispatch | Scheduler concurrency verified |
| **Phase 5** | Transactional Outbox & Kafka Dispatch | Atomic outbox writes, relay, priority topics, worker consumers | End-to-end dispatch is verified |
| **Phase 6** | Worker Execution, Leases, Retries & DLQ | Handler registry, leases/fencing, heartbeats, retries, DLQ and replay | Recovery and retry tests pass |
| **Phase 7** | React + TypeScript Frontend | Login, dashboard, jobs, executions, DLQ, worker views | UI integrates with the Control Plane |
| **Phase 8** | Observability, CI/CD & Production Polish | Metrics, dashboards, CI, operational docs | Full local stack and CI checks pass |
