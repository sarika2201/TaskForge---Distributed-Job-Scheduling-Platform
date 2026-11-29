-- V7: Replace the Phase 2 operator/viewer role model with Phase 3 ADMIN/USER roles.
-- Existing non-admin accounts retain access as standard users.
ALTER TABLE users DROP CONSTRAINT users_role_check;
UPDATE users SET role = 'USER' WHERE role IN ('OPERATOR', 'VIEWER');
ALTER TABLE users ALTER COLUMN role SET DEFAULT 'USER';
ALTER TABLE users ADD CONSTRAINT users_role_check CHECK (role IN ('ADMIN', 'USER'));
COMMENT ON COLUMN users.role IS 'Authorization role: ADMIN or USER.';
