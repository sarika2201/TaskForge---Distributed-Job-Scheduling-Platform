# TaskForge – REST API Design

## 1. API Conventions

- **Base Path:** `/api/v1`
- **Content Type:** `application/json`
- **Authentication:** `Authorization: Bearer <jwt_access_token>` (stateless JWT)
- **Pagination:** Standard query parameters `page` (0-indexed, default `0`), `size` (default `20`, max `100`), and `sort` (e.g., `createdAt,desc`).
- **DTO Isolation:** Controllers never accept or return JPA entities directly; every request and response uses explicit DTOs.

---

## 2. Standard Response & Error Format

### 2.1 Paginated Response Envelope
```json
{
  "content": [],
  "page": 0,
  "size": 20,
  "totalElements": 125,
  "totalPages": 7,
  "last": false
}
```

### 2.2 Centralized Error Envelope (`ErrorResponse`)
```json
{
  "timestamp": "2026-11-29T11:15:00Z",
  "status": 400,
  "error": "VALIDATION_FAILED",
  "message": "Invalid job configuration",
  "path": "/api/v1/jobs",
  "traceId": "c8f92e1a-4b23-4b11-9c71-2a3f8b1a9910",
  "fieldErrors": [
    {
      "field": "cronExpression",
      "message": "Valid cron expression is required when scheduleType is CRON"
    }
  ]
}
```

---

## 3. Endpoint Catalog

### 3.1 Authentication (`/api/v1/auth`)

| Method | Endpoint | Access | Purpose |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/auth/register` | Public | Register a new user account |
| `POST` | `/api/v1/auth/login` | Public | Authenticate and obtain JWT access + refresh tokens |
| `POST` | `/api/v1/auth/refresh` | Public | Exchange a valid refresh token for a new access token |
| `GET` | `/api/v1/auth/me` | Authenticated | Return current user profile and role |

### 3.2 Jobs Management (`/api/v1/jobs`)

| Method | Endpoint | Access | Purpose |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/jobs` | `ADMIN`, `OPERATOR` | Create a new job definition |
| `GET` | `/api/v1/jobs` | All Authenticated | List jobs with filters (`status`, `priority`, `jobType`, `search`) |
| `GET` | `/api/v1/jobs/{jobId}` | All Authenticated | Get full details of a specific job |
| `PATCH` | `/api/v1/jobs/{jobId}` | `ADMIN`, Owner `OPERATOR` | Update mutable job fields (description, schedule, retries, priority) |
| `POST` | `/api/v1/jobs/{jobId}/pause` | `ADMIN`, Owner `OPERATOR` | Pause an `ACTIVE` job |
| `POST` | `/api/v1/jobs/{jobId}/resume` | `ADMIN`, Owner `OPERATOR` | Resume a `PAUSED` job and recompute `nextRunAt` |
| `POST` | `/api/v1/jobs/{jobId}/trigger` | `ADMIN`, Owner `OPERATOR` | Manually trigger an immediate execution (supports `Idempotency-Key` header) |
| `DELETE` | `/api/v1/jobs/{jobId}` | `ADMIN`, Owner `OPERATOR` | Cancel / archive a job |

#### Sample `POST /api/v1/jobs` Request
```json
{
  "name": "send-daily-digest-webhook",
  "description": "Notify analytics service of daily digest readiness",
  "jobType": "HTTP_WEBHOOK",
  "payload": {
    "url": "https://api.example.com/webhooks/digest",
    "method": "POST",
    "headers": {
      "X-Source": "taskforge"
    },
    "body": {
      "reportType": "DAILY"
    }
  },
  "priority": "HIGH",
  "scheduleType": "CRON",
  "cronExpression": "0 0 8 * * *",
  "timezone": "Asia/Kolkata",
  "maxRetries": 3,
  "backoffStrategy": "EXPONENTIAL_JITTER",
  "initialRetryDelaySeconds": 15,
  "timeoutSeconds": 30,
  "idempotencyKey": "digest-job-v1"
}
```

### 3.3 Executions & Logs (`/api/v1/executions`)

| Method | Endpoint | Access | Purpose |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/executions` | All Authenticated | List executions filtered by `jobId`, `status`, `priority`, `workerId`, date range |
| `GET` | `/api/v1/executions/{executionId}` | All Authenticated | Get execution metadata, attempt count, lease info, and result/error |
| `GET` | `/api/v1/executions/{executionId}/logs` | All Authenticated | Fetch chronological execution logs |
| `POST` | `/api/v1/executions/{executionId}/cancel` | `ADMIN`, Owner `OPERATOR` | Cancel `PENDING`/`QUEUED`/`RETRY_SCHEDULED` or signal cancel on `RUNNING` |

### 3.4 Dead-Letter Queue (`/api/v1/dlq`)

| Method | Endpoint | Access | Purpose |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/dlq` | All Authenticated | List dead-lettered executions (filterable by `replayed`, `jobId`) |
| `GET` | `/api/v1/dlq/{dlqId}` | All Authenticated | Inspect failure reason, payload snapshot, and replay status |
| `POST` | `/api/v1/dlq/{dlqId}/replay` | `ADMIN`, Owner `OPERATOR` | Create a fresh `job_executions` record (`DLQ_REPLAY`) and mark DLQ replayed |

### 3.5 Workers, Dashboard, Audit & Users

| Method | Endpoint | Access | Purpose |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/workers` | All Authenticated | List registered worker nodes, live Redis/DB heartbeat status, active slots |
| `GET` | `/api/v1/workers/{workerId}` | All Authenticated | Inspect details for a single worker node |
| `GET` | `/api/v1/dashboard/summary` | All Authenticated | Aggregated job counts, execution success/failure metrics, queue backlog |
| `GET` | `/api/v1/audit-logs` | `ADMIN` | Query immutable administrative & lifecycle audit events |
| `GET` | `/api/v1/users` | `ADMIN` | List platform users |
| `PATCH` | `/api/v1/users/{userId}/role` | `ADMIN` | Update a user's role (`ADMIN`, `OPERATOR`, `VIEWER`) |
| `PATCH` | `/api/v1/users/{userId}/status` | `ADMIN` | Enable or disable a user account |

### 3.6 Observability Endpoints

| Method | Endpoint | Access | Purpose |
| :--- | :--- | :--- | :--- |
| `GET` | `/actuator/health` | Public (Liveness/Readiness) | Spring Boot health probe for Docker/load balancers |
| `GET` | `/actuator/prometheus` | Internal / Scraped | Prometheus metrics endpoint |

---

## 4. Validation & Conflict Semantics

- `400 Bad Request`: Bean Validation errors, invalid cron expression, unregistered `jobType`, or invalid payload schema.
- `401 Unauthorized`: Missing, expired, or invalid JWT.
- `403 Forbidden`: Insufficient RBAC role or attempting to modify another user's job as `OPERATOR`.
- `404 Not Found`: Unknown job, execution, DLQ entry, or worker ID.
- `409 Conflict`: Illegal state transition (e.g., pausing a `CANCELLED` job, replaying an already-replayed DLQ entry) or duplicate `idempotencyKey`.
- `429 Too Many Requests`: Redis-backed rate limit exceeded on auth or trigger endpoints.
