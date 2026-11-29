-- V2: Create users table
-- Stores authenticated platform accounts with RBAC role.

CREATE TABLE users (
    id            UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    username      VARCHAR(64)  NOT NULL UNIQUE,
    email         VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role          VARCHAR(20)  NOT NULL DEFAULT 'OPERATOR'
                               CHECK (role IN ('ADMIN', 'OPERATOR', 'VIEWER')),
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_users_email    ON users (email);
CREATE INDEX idx_users_username ON users (username);

COMMENT ON TABLE  users              IS 'Authenticated TaskForge platform accounts.';
COMMENT ON COLUMN users.role         IS 'RBAC role: ADMIN, OPERATOR or VIEWER.';
COMMENT ON COLUMN users.password_hash IS 'BCrypt-hashed password (cost >= 10). Never store plain-text.';
