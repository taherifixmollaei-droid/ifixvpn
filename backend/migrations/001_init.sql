-- IFIXVPN schema. License/device rules live in plpgsql so they are atomic (row locks) and testable with psql.

CREATE TABLE admins (
  id            serial PRIMARY KEY,
  username      text UNIQUE NOT NULL,
  password_hash text NOT NULL,
  created_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE licenses (
  id                 serial PRIMARY KEY,
  key                text UNIQUE NOT NULL,
  label              text NOT NULL DEFAULT '',
  note               text NOT NULL DEFAULT '',
  max_devices        int  NOT NULL DEFAULT 1 CHECK (max_devices BETWEEN 1 AND 1000),
  duration_days      int  CHECK (duration_days IS NULL OR duration_days > 0),
  expires_at         timestamptz,                 -- NULL until first activation when duration_days is set
  first_activated_at timestamptz,
  status             text NOT NULL DEFAULT 'active' CHECK (status IN ('active','revoked')),
  created_at         timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE devices (
  id          serial PRIMARY KEY,
  license_id  int  NOT NULL REFERENCES licenses(id) ON DELETE CASCADE,
  device_id   text NOT NULL,
  device_name text NOT NULL DEFAULT '',
  app_version text NOT NULL DEFAULT '',
  revoked     boolean NOT NULL DEFAULT false,
  first_seen  timestamptz NOT NULL DEFAULT now(),
  last_seen   timestamptz NOT NULL DEFAULT now(),
  UNIQUE (license_id, device_id)
);

CREATE TABLE subscriptions (
  id              serial PRIMARY KEY,
  name            text NOT NULL,
  url             text NOT NULL,
  last_fetched_at timestamptz,
  last_status     text NOT NULL DEFAULT '',
  created_at      timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE servers (
  id         serial PRIMARY KEY,
  name       text NOT NULL,
  link       text NOT NULL,
  active     boolean NOT NULL DEFAULT true,
  sort       int NOT NULL DEFAULT 0,
  source_id  int REFERENCES subscriptions(id) ON DELETE CASCADE,  -- NULL = added manually
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX servers_link_uq ON servers (link);

CREATE TABLE app_versions (
  id           serial PRIMARY KEY,
  version      text NOT NULL,
  version_code int  NOT NULL,
  download_url text NOT NULL,
  notes        text NOT NULL DEFAULT '',
  mandatory    boolean NOT NULL DEFAULT false,
  active       boolean NOT NULL DEFAULT true,
  created_at   timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE logs (
  id     bigserial PRIMARY KEY,
  at     timestamptz NOT NULL DEFAULT now(),
  actor  text NOT NULL,
  action text NOT NULL,
  detail jsonb NOT NULL DEFAULT '{}'
);
CREATE INDEX logs_at_idx ON logs (at DESC);

-- Activation: validates the key, binds the device (atomically honoring max_devices), starts the clock on first use.
CREATE FUNCTION ifix_activate(p_key text, p_device_id text, p_device_name text, p_app_version text)
RETURNS TABLE (code text, license_id int, expires_at timestamptz, max_devices int, devices_used int)
LANGUAGE plpgsql AS $$
DECLARE
  l licenses%ROWTYPE;
  d devices%ROWTYPE;
  used int;
BEGIN
  SELECT * INTO l FROM licenses WHERE key = p_key FOR UPDATE;
  IF NOT FOUND THEN
    RETURN QUERY SELECT 'invalid_license'::text, NULL::int, NULL::timestamptz, NULL::int, NULL::int; RETURN;
  END IF;
  IF l.status <> 'active' THEN
    RETURN QUERY SELECT 'revoked'::text, l.id, l.expires_at, l.max_devices, NULL::int; RETURN;
  END IF;
  IF l.expires_at IS NOT NULL AND l.expires_at <= now() THEN
    RETURN QUERY SELECT 'expired'::text, l.id, l.expires_at, l.max_devices, NULL::int; RETURN;
  END IF;

  SELECT * INTO d FROM devices dv WHERE dv.license_id = l.id AND dv.device_id = p_device_id;
  IF FOUND THEN
    IF d.revoked THEN
      RETURN QUERY SELECT 'device_revoked'::text, l.id, l.expires_at, l.max_devices, NULL::int; RETURN;
    END IF;
    UPDATE devices SET last_seen = now(), device_name = p_device_name, app_version = p_app_version WHERE id = d.id;
  ELSE
    SELECT count(*) INTO used FROM devices dv WHERE dv.license_id = l.id AND NOT dv.revoked;
    IF used >= l.max_devices THEN
      RETURN QUERY SELECT 'device_limit'::text, l.id, l.expires_at, l.max_devices, used; RETURN;
    END IF;
    INSERT INTO devices (license_id, device_id, device_name, app_version) VALUES (l.id, p_device_id, p_device_name, p_app_version);
  END IF;

  IF l.first_activated_at IS NULL THEN
    UPDATE licenses SET first_activated_at = now(),
           expires_at = CASE WHEN l.expires_at IS NULL AND l.duration_days IS NOT NULL
                             THEN now() + make_interval(days => l.duration_days) ELSE l.expires_at END
     WHERE id = l.id RETURNING licenses.expires_at INTO l.expires_at;
  END IF;

  SELECT count(*) INTO used FROM devices dv WHERE dv.license_id = l.id AND NOT dv.revoked;
  RETURN QUERY SELECT 'ok'::text, l.id, l.expires_at, l.max_devices, used;
END $$;

-- Re-validation for an already bound device (token refresh / server list).
CREATE FUNCTION ifix_check(p_license_id int, p_device_id text, p_touch boolean DEFAULT true)
RETURNS TABLE (code text, expires_at timestamptz, max_devices int, devices_used int)
LANGUAGE plpgsql AS $$
DECLARE
  l licenses%ROWTYPE;
  d devices%ROWTYPE;
  used int;
BEGIN
  SELECT * INTO l FROM licenses WHERE id = p_license_id;
  IF NOT FOUND THEN RETURN QUERY SELECT 'invalid_license'::text, NULL::timestamptz, NULL::int, NULL::int; RETURN; END IF;
  IF l.status <> 'active' THEN RETURN QUERY SELECT 'revoked'::text, l.expires_at, l.max_devices, NULL::int; RETURN; END IF;
  IF l.expires_at IS NOT NULL AND l.expires_at <= now() THEN
    RETURN QUERY SELECT 'expired'::text, l.expires_at, l.max_devices, NULL::int; RETURN;
  END IF;
  SELECT * INTO d FROM devices dv WHERE dv.license_id = l.id AND dv.device_id = p_device_id;
  IF NOT FOUND OR d.revoked THEN
    RETURN QUERY SELECT 'device_revoked'::text, l.expires_at, l.max_devices, NULL::int; RETURN;
  END IF;
  IF p_touch THEN UPDATE devices SET last_seen = now() WHERE id = d.id; END IF;
  SELECT count(*) INTO used FROM devices dv WHERE dv.license_id = l.id AND NOT dv.revoked;
  RETURN QUERY SELECT 'ok'::text, l.expires_at, l.max_devices, used;
END $$;
