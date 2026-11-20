ALTER TABLE servers
  ADD COLUMN IF NOT EXISTS last_ok_at   timestamptz,
  ADD COLUMN IF NOT EXISTS last_fail_at timestamptz,
  ADD COLUMN IF NOT EXISTS fail_streak  int NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS last_check_at timestamptz;

CREATE INDEX IF NOT EXISTS servers_health_idx ON servers (active, fail_streak, last_ok_at);
