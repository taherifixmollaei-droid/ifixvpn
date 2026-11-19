ALTER TABLE admins ADD COLUMN IF NOT EXISTS role text NOT NULL DEFAULT 'owner';
DO $$ BEGIN
  ALTER TABLE admins ADD CONSTRAINT admins_role_check CHECK (role = ANY (ARRAY['owner','support','viewer']));
EXCEPTION WHEN duplicate_object THEN NULL;
END $$;

ALTER TABLE licenses ADD COLUMN IF NOT EXISTS tags text NOT NULL DEFAULT '';
ALTER TABLE licenses ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

ALTER TABLE orders ADD COLUMN IF NOT EXISTS admin_note text NOT NULL DEFAULT '';
ALTER TABLE orders ADD COLUMN IF NOT EXISTS reject_reason text NOT NULL DEFAULT '';

CREATE TABLE IF NOT EXISTS admin_sessions (
  id bigserial PRIMARY KEY,
  admin_id int NOT NULL REFERENCES admins(id) ON DELETE CASCADE,
  token_jti text NOT NULL,
  ip text NOT NULL DEFAULT '',
  user_agent text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now(),
  revoked_at timestamptz
);
CREATE INDEX IF NOT EXISTS admin_sessions_admin_idx ON admin_sessions(admin_id);

INSERT INTO settings (key, value) VALUES
  ('telegram_bot_token', ''),
  ('telegram_admin_chat_id', ''),
  ('marzban_api_url', 'https://nude.kanganifix.com'),
  ('marzban_api_token', '')
ON CONFLICT (key) DO NOTHING;
