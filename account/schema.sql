-- Account di UNICUM (server `unicum-account`, database D1 `unicum-account` in Europa).
-- Un account serve solo a chi vuole il backup sul cloud o l'AI: l'app funziona anche senza.
-- Dati tenuti al minimo: email, data di creazione, sessioni. Nessun dato di salute passa da qui.

CREATE TABLE IF NOT EXISTS users (
  id TEXT PRIMARY KEY,               -- id casuale, mai l'email
  email TEXT NOT NULL UNIQUE,        -- minuscola
  created_at INTEGER NOT NULL,
  last_login_at INTEGER NOT NULL
);

-- Codici a 6 cifre mandati per email. Si salva solo l'impronta (HMAC), dura 10 minuti, 5 tentativi, una volta sola.
-- Le righe restano un giorno (servono anche a contare quanti codici ha chiesto un indirizzo).
CREATE TABLE IF NOT EXISTS login_codes (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  email TEXT NOT NULL,
  code_hash TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  attempts INTEGER NOT NULL DEFAULT 0,
  used INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS login_codes_email ON login_codes (email, created_at);

-- Un telefono collegato all'account. Il token sta solo sul telefono; qui l'impronta. Togliere la riga = uscire.
CREATE TABLE IF NOT EXISTS sessions (
  token_hash TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
  device TEXT,                       -- nome libero mandato dall'app (es. modello del telefono)
  created_at INTEGER NOT NULL,
  last_used_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS sessions_user ON sessions (user_id);
