-- V8: Persist revocable login sessions and hashed refresh tokens.
CREATE TABLE auth_sessions (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id            UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    refresh_token_hash VARCHAR(64) NOT NULL UNIQUE,
    expires_at         TIMESTAMPTZ NOT NULL,
    revoked_at         TIMESTAMPTZ,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version            BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_auth_sessions_user ON auth_sessions (user_id, created_at DESC);
CREATE INDEX idx_auth_sessions_active_expiry ON auth_sessions (expires_at) WHERE revoked_at IS NULL;
COMMENT ON TABLE auth_sessions IS 'Revocable login sessions; refresh tokens are stored only as SHA-256 digests.';
