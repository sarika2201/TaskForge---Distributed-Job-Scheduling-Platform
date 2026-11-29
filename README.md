# TaskForge – Distributed Job Scheduling Platform

TaskForge is a distributed job scheduling and asynchronous task execution platform built from scratch with **Java 21**, **Spring Boot**, **PostgreSQL**, **Redis**, **Apache Kafka**, and **React + TypeScript**.

> **Current Status:** Phase 5 (PostgreSQL-backed Scheduling Engine) implemented. The Control Plane polls due schedules, claims them with PostgreSQL row locks, and atomically writes execution and outbox records. Unit and Testcontainers coverage includes schedule calculations, duplicate prevention, and concurrent claims; PostgreSQL integration tests are skipped when Docker Desktop is unavailable on the host.

---

## Project Structure

```text
TaskForge/
├── backend/
│   ├── pom.xml                        # Parent Maven POM (Java 21 target, Spring Boot 3.5.16)
│   ├── mvnw / mvnw.cmd                # Maven Wrapper (Apache Maven 3.9.16)
│   ├── taskforge-common/              # Shared domain enums, Kafka topic constants, event DTOs
│   ├── taskforge-control-plane/       # REST API, Scheduler, Transactional Outbox Relay, Lease Reaper
│   └── taskforge-worker/              # Stateless distributed worker nodes
├── frontend/                          # React + TypeScript + Vite + Tailwind CSS console
├── infrastructure/
│   ├── docker-compose.yml             # PostgreSQL 16, Redis 7, Apache Kafka (KRaft), Kafka UI
│   └── postgres/init.sql              # PostgreSQL initialization extensions
├── scripts/
│   ├── dev-up.ps1                     # Windows PowerShell infra startup helper
│   └── dev-up.sh                      # Linux/macOS/WSL infra startup helper
├── docs/                              # Architecture, design, and setup documentation
├── .env.example                       # Environment variable template (copy to .env)
└── .gitignore
```

---

## Architecture Highlights

- **PostgreSQL as Source of Truth:** Job definitions, schedules, execution attempts, logs, outbox events, and dead-letter records live in PostgreSQL.
- **Safe Multi-Replica Scheduling:** Uses PostgreSQL `SELECT ... FOR UPDATE SKIP LOCKED` so multiple Control-Plane instances never claim the same scheduled run.
- **Timezone-Aware Schedules:** Supports one-time/delayed jobs, second-based recurring intervals, and five- or six-field cron expressions in an IANA timezone. Cron occurrences are calculated as zoned times, including daylight-saving transitions.
- **Bounded Scheduler Transactions:** Each poll claims a configurable batch and atomically creates the unique execution, advances the schedule, and writes the outbox event. Kafka I/O stays outside the transaction.
- **Transactional Outbox -> Kafka:** Execution records and outbox events are committed in one ACID transaction and relayed reliably to priority Kafka topics (`taskforge.jobs.high`, `taskforge.jobs.normal`, `taskforge.jobs.low`).
- **Lease-Based Workers & Fencing Tokens:** Independent worker nodes acquire time-bounded PostgreSQL leases, emit Redis heartbeats, and guard completion updates with monotonic fencing tokens so crashed/zombie workers cannot corrupt state.
- **Allow-Listed Execution Only:** Workers run only compiled, registered `JobHandler` implementations—never arbitrary user-submitted code.

---

## Quick Start

See the full instructions in [Setup & Running Guide](docs/SETUP_AND_RUNNING.md).

1. Copy environment templates:
   ```powershell
   Copy-Item .env.example .env
   Copy-Item frontend\.env.example frontend\.env
   ```
2. Start Docker infrastructure (PostgreSQL, Redis, Kafka, Kafka UI):
   ```powershell
   .\scripts\dev-up.ps1
   ```
3. Test & run backend services:
   ```powershell
   cd backend
   .\mvnw.cmd test
   .\mvnw.cmd -pl taskforge-control-plane spring-boot:run
   .\mvnw.cmd -pl taskforge-worker spring-boot:run
   ```
4. Build & run frontend:
   ```powershell
   cd frontend
   npm install
   npm run dev
   ```

---

## Documentation

### Scheduling behavior

- Configure polling with `SCHEDULER_POLL_INTERVAL_MS` (default `1000`) and `SCHEDULER_BATCH_SIZE` (default `50`). Set `SCHEDULER_ENABLED=false` on API-only instances.
- `ONCE` supports immediate or delayed execution through `nextRunAt`; `INTERVAL` repeats every positive number of seconds; `CRON` accepts five fields (minute precision) or six fields (second precision) and uses the supplied IANA timezone (UTC by default).
- Cron times are evaluated in the configured timezone. A local time skipped by a daylight-saving clock change has no occurrence that day. During a fall-back overlap, both matching instants are scheduled (for example, a repeated 01:30 runs twice). Store and compare execution instants in UTC.
- `FIRE_ONCE_AND_ADVANCE` (default) dispatches one overdue occurrence and advances to the next time after the current instant. `CATCH_UP_SEQUENTIAL` dispatches one overdue occurrence per polling cycle until caught up.
- Schedule claiming uses short PostgreSQL transactions with `FOR UPDATE SKIP LOCKED`. A unique execution idempotency key for each job and scheduled instant provides a database-level duplicate guard. The execution and Kafka outbox record commit together; the scheduler does not use Redis for schedule state.

| Document | Description |
| :--- | :--- |
| [Setup & Running Guide](docs/SETUP_AND_RUNNING.md) | Prerequisites, environment config, Docker, backend & frontend commands |
| [Project Overview](docs/PROJECT_OVERVIEW.md) | Vision, core problems solved, and tech stack summary |
| [Requirements](docs/REQUIREMENTS.md) | Functional requirements, RBAC matrix, and non-functional requirements |
| [System Architecture](docs/SYSTEM_ARCHITECTURE.md) | Component design, Kafka priority/fairness strategy, and Mermaid diagrams |
| [Database Design](docs/DATABASE_DESIGN.md) | PostgreSQL ERD, tables, constraints, and indexing strategy |
| [API Design](docs/API_DESIGN.md) | REST endpoints, DTO contracts, and centralized error structure |
| [Execution Flow](docs/EXECUTION_FLOW.md) | Lifecycle state machines, outbox flow, lease recovery, and idempotency |
| [Technical Decisions](docs/TECHNICAL_DECISIONS.md) | Architectural rationale, trade-offs, and avoided complexity |
| [Development Roadmap](docs/DEVELOPMENT_ROADMAP.md) | Phased build plan from Phase 0 through Phase 7 |
