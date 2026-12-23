CREATE TABLE IF NOT EXISTS bug_reports (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  ts INTEGER NOT NULL,
  source TEXT NOT NULL,
  platform TEXT NOT NULL,
  app_version TEXT NOT NULL,
  device_manufacturer TEXT NOT NULL,
  device_model TEXT NOT NULL,
  console TEXT NOT NULL,
  game TEXT NOT NULL,
  core TEXT NOT NULL DEFAULT '',
  description TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_bug_reports_ts ON bug_reports(ts DESC, id DESC);
