CREATE TABLE IF NOT EXISTS anonymous_trials (
  device_hash TEXT PRIMARY KEY,
  platform TEXT NOT NULL CHECK (platform IN ('android', 'windows')),
  started_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_anonymous_trials_expiry ON anonymous_trials(expires_at);
