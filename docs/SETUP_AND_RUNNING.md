# TaskForge – Setup & Running Guide

## 1. Prerequisites

| Tool | Required Version | Notes |
| :--- | :--- | :--- |
| **Java JDK** | 21 (LTS) or 25 (targeting `--release 21`) | Eclipse Temurin recommended |
| **Maven** | Included via `./mvnw` / `mvnw.cmd` | No global Maven installation required |
| **Node.js & npm** | Node 20+ / npm 10+ | Used for the React + Vite frontend |
| **Docker & Docker Compose** | Docker Desktop (Compose v2) | Runs PostgreSQL 16, Redis 7, Kafka KRaft, Kafka UI |

---

## 2. Environment Configuration

1. Copy the root environment template and replace the `JWT_SECRET` placeholder with a randomly generated secret of at least 32 bytes. Update `POSTGRES_PASSWORD` too:
   ```powershell
   Copy-Item .env.example .env
   ```
   *(Linux/macOS/WSL: `cp .env.example .env`)*

2. Copy the frontend environment template:
   ```powershell
   Copy-Item frontend\.env.example frontend\.env
   ```

3. Set a long random `WORKER_REGISTRATION_TOKEN` in `.env`. The control plane and every worker
   must use the same value. Compose workers use their container hostname as a unique worker ID.

> **Security Note:** `.env` files are ignored by `.gitignore`. Never commit real credentials or secrets. The application requires `JWT_SECRET` and rejects signing keys shorter than 32 bytes. See [AUTHENTICATION.md](AUTHENTICATION.md) for token settings and the API flow.

---

## 3. Start the Platform and Multiple Workers

From the repository root, start the platform with three independent worker instances:

```bash
docker compose -f infrastructure/docker-compose.yml --env-file .env up -d --build --scale worker=3
```

Workers use separate Kafka consumer groups for each priority tier, register through the
control-plane API, and heartbeat every five seconds. `WORKER_CONCURRENCY` sets each worker's
maximum simultaneous job count. Scale later with the same compose file and env file, for example
`docker compose -f infrastructure/docker-compose.yml --env-file .env up -d --scale worker=5`.
`WORKER_LISTENER_CONCURRENCY` controls consumer threads per priority tier; increase it when
raising `WORKER_CONCURRENCY` so more Kafka partitions can feed the configured execution capacity.

Exposed local endpoints:
- **PostgreSQL:** `localhost:5432`
- **Redis:** `localhost:6379`
- **Kafka:** `localhost:9092`
- **Kafka UI:** `http://localhost:8090`
- **Worker management API:** `http://localhost:8080/api/v1/workers` (admin JWT required)

Workers self-register at `POST /api/v1/workers/register`, heartbeat at
`POST /api/v1/workers/{workerId}/heartbeat`, and report draining status through
`PUT /api/v1/workers/{workerId}/status`. These routes require the shared
`X-Worker-Token` configured by `WORKER_REGISTRATION_TOKEN`.

---

## 4. Build, Test, and Run Backend Services

All backend commands run from `backend/` using the Maven Wrapper:

### Build & Run Unit Tests
```powershell
cd backend
.\mvnw.cmd test
```

### Run the Control-Plane Service (port `8080`)
Load `.env` into your shell session (or pass env vars) and run:
```powershell
cd backend
.\mvnw.cmd -pl taskforge-control-plane spring-boot:run
```

### Run the Worker Service (port `8081`)
In a separate terminal with `.env` loaded:
```powershell
cd backend
.\mvnw.cmd -pl taskforge-worker spring-boot:run
```

### Health Check Endpoints
- Control Plane Actuator Health: `http://localhost:8080/actuator/health`
- Control Plane Infrastructure Health: `http://localhost:8080/api/v1/health`
- Worker Actuator Health: `http://localhost:8081/actuator/health`
- Worker Infrastructure Health: `http://localhost:8081/api/v1/worker/health`

---

## 5. Install, Build, and Run Frontend

From `frontend/`:
```powershell
cd frontend
npm install
npm run build
npm run dev
```

Open `http://localhost:5173` in your browser to view the TaskForge Control Console and check live Control-Plane health status.
