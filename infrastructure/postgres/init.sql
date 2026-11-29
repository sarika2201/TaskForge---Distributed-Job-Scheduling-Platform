-- TaskForge PostgreSQL initialization script
-- Ensures UUID generation helpers are available for subsequent migrations.
CREATE EXTENSION IF NOT EXISTS pgcrypto;
