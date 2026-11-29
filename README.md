# TaskForge – Distributed Job Scheduling Platform

TaskForge is a distributed job scheduling and asynchronous task execution platform built from scratch with **Java 21**, **Spring Boot**, **PostgreSQL**, **Redis**, **Apache Kafka**, and **React + TypeScript**.

> **Current Status:** Phase 4 (Job Management REST APIs) implemented. Authentication, persistence, job management REST APIs (`/api/v1/jobs`), and Swagger/OpenAPI documentation (`/swagger-ui.html`) are implemented and tested; Testcontainers persistence tests are skipped when Docker Desktop is unavailable on the host.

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
