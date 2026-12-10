-- Native client support tables.
--
--   device_tokens          — per-device push registration (FCM/Web Push style)
--   upload_checkpoints     — durable multipart resume points keyed by owner + hash
--   login_reminders        — passwordless magic sign-in links for OAuth-only accounts
--   purchase_verifications — server-side store purchase receipts and entitlements
--
-- All additive and idempotent, like every other migration in this folder.

CREATE TABLE IF NOT EXISTS device_tokens (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  platform TEXT NOT NULL DEFAULT 'android',
  token TEXT NOT NULL,
  device_name TEXT,
  app_version TEXT,
  push_enabled INTEGER NOT NULL DEFAULT 1,
  last_seen_at TEXT,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE(user_id, token)
);
CREATE INDEX IF NOT EXISTS idx_device_tokens_user ON device_tokens(user_id);

CREATE TABLE IF NOT EXISTS upload_checkpoints (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  device_id TEXT NOT NULL,
  fingerprint TEXT NOT NULL,
  upload_id TEXT NOT NULL,
  parts_done TEXT NOT NULL DEFAULT '[]',
  bytes_sent INTEGER NOT NULL DEFAULT 0,
  total_bytes INTEGER NOT NULL DEFAULT 0,
  filename TEXT,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE(user_id, device_id, fingerprint)
);
CREATE INDEX IF NOT EXISTS idx_upload_checkpoints_owner ON upload_checkpoints(user_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS login_reminders (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token_hash TEXT NOT NULL UNIQUE,
  expires_at TEXT NOT NULL,
  consumed_at TEXT,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_login_reminders_expiry ON login_reminders(expires_at);

CREATE TABLE IF NOT EXISTS purchase_verifications (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  store TEXT NOT NULL,
  product_id TEXT NOT NULL,
  purchase_token TEXT NOT NULL,
  purchase_state INTEGER,
  plan_id TEXT,
  interval TEXT,
  acknowledged INTEGER NOT NULL DEFAULT 0,
  raw TEXT NOT NULL DEFAULT '{}',
  verified_at TEXT,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE(store, purchase_token)
);
CREATE INDEX IF NOT EXISTS idx_purchase_user ON purchase_verifications(user_id, created_at DESC);

-- The login_reminder flow reuses the reset-password surface; nothing else needed.
