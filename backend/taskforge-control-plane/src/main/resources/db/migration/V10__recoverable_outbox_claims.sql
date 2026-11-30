ALTER TABLE outbox_events DROP CONSTRAINT outbox_events_status_check;
ALTER TABLE outbox_events ADD CONSTRAINT outbox_events_status_check
    CHECK (status IN ('PENDING','PUBLISHING','PUBLISHED','FAILED'));
ALTER TABLE outbox_events ADD COLUMN claim_token UUID;
ALTER TABLE outbox_events ADD COLUMN lease_expires_at TIMESTAMPTZ;
CREATE INDEX idx_outbox_expired_claims ON outbox_events (status, lease_expires_at)
    WHERE status = 'PUBLISHING';
