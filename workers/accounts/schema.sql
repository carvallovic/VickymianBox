CREATE TABLE IF NOT EXISTS accounts (
  uid TEXT PRIMARY KEY,
  email TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  device_limit INTEGER NOT NULL DEFAULT 1 CHECK (device_limit >= 1),
  suspended INTEGER NOT NULL DEFAULT 0 CHECK (suspended IN (0, 1))
);
CREATE UNIQUE INDEX IF NOT EXISTS idx_accounts_email ON accounts(email COLLATE NOCASE);

CREATE TABLE IF NOT EXISTS devices (
  uid TEXT NOT NULL REFERENCES accounts(uid) ON DELETE CASCADE,
  fingerprint TEXT NOT NULL,
  public_key TEXT NOT NULL,
  label TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  last_seen_at INTEGER NOT NULL,
  PRIMARY KEY (uid, fingerprint)
);

CREATE TABLE IF NOT EXISTS challenges (
  nonce TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  expires_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS verification_requests (
  uid TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_verification_requests_uid_time ON verification_requests(uid, created_at);
CREATE INDEX IF NOT EXISTS idx_verification_requests_time ON verification_requests(created_at);

CREATE TABLE IF NOT EXISTS password_reset_requests (
  email_hash TEXT NOT NULL,
  ip_hash TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_password_reset_email_time ON password_reset_requests(email_hash, created_at);
CREATE INDEX IF NOT EXISTS idx_password_reset_ip_time ON password_reset_requests(ip_hash, created_at);
CREATE INDEX IF NOT EXISTS idx_password_reset_time ON password_reset_requests(created_at);

CREATE TABLE IF NOT EXISTS anonymous_trials (
  device_hash TEXT PRIMARY KEY,
  platform TEXT NOT NULL CHECK (platform IN ('android', 'windows')),
  started_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_anonymous_trials_expiry ON anonymous_trials(expires_at);
