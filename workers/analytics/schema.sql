-- VickymianBox Anonymous Analytics Schema (Cloudflare D1)
-- Sin PII: no almacena IP, correos, IMEI ni identificadores persistentes del dispositivo.

CREATE TABLE IF NOT EXISTS events (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  ts INTEGER NOT NULL,
  day TEXT NOT NULL,
  event TEXT NOT NULL,
  platform TEXT NOT NULL,
  app_version TEXT NOT NULL,
  console_id TEXT NOT NULL DEFAULT '',
  game_name TEXT NOT NULL DEFAULT '',
  core TEXT NOT NULL DEFAULT '',
  detail TEXT NOT NULL DEFAULT '',
  duration_sec INTEGER NOT NULL DEFAULT 0,
  country TEXT NOT NULL DEFAULT '',
  session_token TEXT NOT NULL DEFAULT '',
  device_manufacturer TEXT NOT NULL DEFAULT '',
  device_model TEXT NOT NULL DEFAULT ''
);

CREATE INDEX IF NOT EXISTS idx_events_day_event ON events(day, event);
CREATE INDEX IF NOT EXISTS idx_events_console_day ON events(console_id, day);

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

CREATE TABLE IF NOT EXISTS game_stats (
  console_id TEXT NOT NULL,
  game_name TEXT NOT NULL,
  downloads_complete INTEGER NOT NULL DEFAULT 0,
  downloads_fail INTEGER NOT NULL DEFAULT 0,
  plays INTEGER NOT NULL DEFAULT 0,
  play_seconds INTEGER NOT NULL DEFAULT 0,
  core_switches INTEGER NOT NULL DEFAULT 0,
  last_seen_day TEXT NOT NULL,
  PRIMARY KEY (console_id, game_name)
);

CREATE TABLE IF NOT EXISTS daily_metrics (
  day TEXT NOT NULL,
  platform TEXT NOT NULL,
  event TEXT NOT NULL,
  count INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (day, platform, event)
);
