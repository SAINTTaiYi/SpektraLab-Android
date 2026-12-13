-- The delta manifest, in the existing `spektralab-logs` D1.
-- Run once: wrangler d1 execute spektralab-logs --file=schema.sql --remote
CREATE TABLE IF NOT EXISTS releases (
  version_code  INTEGER PRIMARY KEY,
  version_name  TEXT NOT NULL,
  build_date    TEXT,
  summary       TEXT,
  changelog     TEXT,
  full_url      TEXT NOT NULL,
  full_size     INTEGER NOT NULL,
  full_sha256   TEXT NOT NULL,
  manual_url    TEXT,
  ts            INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS patches (
  from_code  INTEGER NOT NULL,
  to_code    INTEGER NOT NULL,
  url        TEXT NOT NULL,
  size       INTEGER NOT NULL,
  sha256     TEXT NOT NULL,
  ts         INTEGER NOT NULL,
  PRIMARY KEY (from_code, to_code)
);

CREATE INDEX IF NOT EXISTS patches_to_code ON patches(to_code);
