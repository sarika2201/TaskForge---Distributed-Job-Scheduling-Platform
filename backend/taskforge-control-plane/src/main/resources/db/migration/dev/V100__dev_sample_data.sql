-- V100: Development sample data (loaded only in 'local' Spring profile)
-- BCrypt hash below = bcrypt("password123", cost=10)

-- ---- Sample Users ------------------------------------------------------------
INSERT INTO users (id, username, email, password_hash, role, enabled)
VALUES
  ('a0000000-0000-0000-0000-000000000001', 'admin',    'admin@taskforge.local',
   '$2a$10$EixZaYVK1fsbw1ZfbX3OXePaWxn96p36WQoeG6Lruj3vjPGga31lW', 'ADMIN',    TRUE),
  ('a0000000-0000-0000-0000-000000000002', 'operator', 'operator@taskforge.local',
   '$2a$10$EixZaYVK1fsbw1ZfbX3OXePaWxn96p36WQoeG6Lruj3vjPGga31lW', 'OPERATOR', TRUE),
  ('a0000000-0000-0000-0000-000000000003', 'viewer',   'viewer@taskforge.local',
   '$2a$10$EixZaYVK1fsbw1ZfbX3OXePaWxn96p36WQoeG6Lruj3vjPGga31lW', 'VIEWER',   TRUE);

-- ---- Sample Jobs -------------------------------------------------------------
INSERT INTO jobs (id, name, description, job_type, payload, priority, schedule_type,
                  cron_expression, timezone, next_run_at, status,
                  max_retries, backoff_strategy, initial_retry_delay_seconds, timeout_seconds,
                  created_by)
VALUES
  -- High-priority webhook job (cron every hour)
  ('b0000000-0000-0000-0000-000000000001',
   'Hourly Analytics Webhook', 'POST to analytics service every hour.',
   'HTTP_WEBHOOK',
   '{"url":"http://localhost:9000/webhook/analytics","method":"POST","body":{"type":"hourly"}}',
   'HIGH', 'CRON', '0 0 * * * *', 'UTC',
   NOW() + INTERVAL '1 hour', 'ACTIVE',
   3, 'EXPONENTIAL_JITTER', 10, 30,
   'a0000000-0000-0000-0000-000000000002'),

  -- Normal-priority interval job (every 5 minutes)
  ('b0000000-0000-0000-0000-000000000002',
   'Data Sync Every 5 Minutes', 'Syncs local cache with upstream data source.',
   'DATA_SYNC',
   '{"sourceTable":"products","targetEndpoint":"/sync/products"}',
   'NORMAL', 'INTERVAL', NULL, 'UTC',
   NOW() + INTERVAL '5 minutes', 'ACTIVE',
   5, 'EXPONENTIAL', 15, 60,
   'a0000000-0000-0000-0000-000000000002'),

  -- Low-priority one-time cleanup job
  ('b0000000-0000-0000-0000-000000000003',
   'Nightly Cleanup Test', 'Removes temporary files older than 7 days.',
   'SYSTEM_CLEANUP',
   '{"targetDir":"/tmp/taskforge","maxAgeDays":7}',
   'LOW', 'ONCE', NULL, 'UTC',
   NOW() + INTERVAL '8 hours', 'ACTIVE',
   1, 'FIXED', 30, 120,
   'a0000000-0000-0000-0000-000000000001'),

  -- Paused report generation job
  ('b0000000-0000-0000-0000-000000000004',
   'Monthly Report Generator', 'Generates PDF summary report (paused for review).',
   'REPORT_GENERATION',
   '{"reportType":"MONTHLY_SUMMARY","format":"PDF","recipients":["admin@taskforge.local"]}',
   'NORMAL', 'CRON', '0 0 1 * *', 'Asia/Kolkata',
   NULL, 'PAUSED',
   2, 'EXPONENTIAL_JITTER', 20, 300,
   'a0000000-0000-0000-0000-000000000001');

-- ---- Sample Worker Node ------------------------------------------------------
INSERT INTO worker_nodes (worker_id, hostname, status, concurrency_limit, active_executions,
                          supported_job_types, last_heartbeat_at)
VALUES
  ('worker-local-1', 'localhost', 'UP', 10, 0,
   '["HTTP_WEBHOOK","DATA_SYNC","SYSTEM_CLEANUP","REPORT_GENERATION","EMAIL_NOTIFICATION","NOOP_TEST"]',
   NOW() - INTERVAL '5 seconds');
