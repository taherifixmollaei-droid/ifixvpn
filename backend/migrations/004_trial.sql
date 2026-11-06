CREATE TABLE IF NOT EXISTS trial_claims (
  device_id   text PRIMARY KEY,
  license_id  int NOT NULL REFERENCES licenses(id) ON DELETE CASCADE,
  claimed_at  timestamptz NOT NULL DEFAULT now(),
  ip          text NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS trial_claims_at ON trial_claims (claimed_at DESC);
