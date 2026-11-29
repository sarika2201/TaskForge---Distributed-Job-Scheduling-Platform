-- Baseline Flyway migration for TaskForge Control Plane.
-- Domain tables (users, jobs, job_executions, outbox_events, etc.) are added in Phases 2-5.
CREATE EXTENSION IF NOT EXISTS pgcrypto;
