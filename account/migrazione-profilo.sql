-- Da eseguire una volta sui database già creati (nuovi database: basta schema.sql).
ALTER TABLE users ADD COLUMN first_name TEXT;
ALTER TABLE users ADD COLUMN last_name TEXT;
ALTER TABLE users ADD COLUMN birth_date TEXT;
CREATE TABLE IF NOT EXISTS user_photos (
  user_id TEXT PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
  data BLOB NOT NULL,
  updated_at INTEGER NOT NULL
);
