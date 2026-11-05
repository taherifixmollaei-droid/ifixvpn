-- Admin 2FA (TOTP), crash reports from the app.

ALTER TABLE admins
  ADD COLUMN IF NOT EXISTS totp_secret    text,
  ADD COLUMN IF NOT EXISTS totp_enabled   boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS totp_last_step bigint  NOT NULL DEFAULT 0;   -- replay guard: a code is usable once

CREATE TABLE IF NOT EXISTS crash_reports (
  id          serial PRIMARY KEY,
  at          timestamptz NOT NULL DEFAULT now(),
  app_version text NOT NULL DEFAULT '',
  android     text NOT NULL DEFAULT '',
  device      text NOT NULL DEFAULT '',
  trace       text NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS crash_reports_at ON crash_reports (at DESC);
