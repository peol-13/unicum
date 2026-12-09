-- Account di UNICUM (server `unicum-account`, database D1 `unicum-account` in Europa).
-- Un account serve solo a chi vuole il backup sul cloud o l'AI: l'app funziona anche senza.
-- Dati tenuti al minimo: email, data di creazione, sessioni. Nessun dato di salute passa da qui.

CREATE TABLE IF NOT EXISTS users (
  id TEXT PRIMARY KEY,               -- id casuale, mai l'email
  email TEXT NOT NULL UNIQUE,        -- minuscola
  created_at INTEGER NOT NULL,
  last_login_at INTEGER NOT NULL,
  first_name TEXT,                   -- profilo facoltativo
  last_name TEXT,
  birth_date TEXT                    -- aaaa-mm-gg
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

-- Backup dei dati dell'app (solo per chi lo accende): l'ultimo e quello prima. Il file (JSON compresso) arriva dall'app,
-- il Worker lo cifra (AES-GCM, chiave `BACKUP_KEY` del Worker, legato all'utente) e lo spezza in pezzi da ~1 MB
-- perché una riga di D1 non può superare i 2 MB. Si cancella con l'account (ON DELETE CASCADE) o a richiesta.
CREATE TABLE IF NOT EXISTS backups (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id TEXT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
  created_at INTEGER NOT NULL,
  bytes INTEGER NOT NULL,            -- dimensione del file compresso, prima della cifratura
  meals INTEGER NOT NULL DEFAULT 0,  -- quanti alimenti nei pasti e sensazioni: l'app li confronta per non sovrascrivere
  feedback INTEGER NOT NULL DEFAULT 0, -- un backup buono con uno vuoto per sbaglio
  app_version TEXT,
  device TEXT,
  iv TEXT NOT NULL,
  chunks INTEGER NOT NULL,
  complete INTEGER NOT NULL DEFAULT 0 -- 1 = tutti i pezzi scritti
);
CREATE INDEX IF NOT EXISTS backups_user ON backups (user_id, id);

CREATE TABLE IF NOT EXISTS backup_chunks (
  backup_id INTEGER NOT NULL REFERENCES backups (id) ON DELETE CASCADE,
  n INTEGER NOT NULL,
  data TEXT NOT NULL,                -- base64 del pezzo cifrato
  PRIMARY KEY (backup_id, n)
);

-- Foto del profilo: un JPEG già ridotto dall'app (256 px, qualche decina di kB al massimo 80). Una riga per utente.
CREATE TABLE IF NOT EXISTS user_photos (
  user_id TEXT PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
  data BLOB NOT NULL,
  updated_at INTEGER NOT NULL
);

-- Unica (AI): limiti contati sul server, piano, consenso e contatori dei fornitori. Le crea anche il Worker da solo
-- alla prima richiesta (src/aiquota.ts); qui sono per la documentazione e per la prova in locale.
CREATE TABLE IF NOT EXISTS ai_usage (
  user_id TEXT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
  day TEXT NOT NULL,                  -- aaaa-mm-gg, ora italiana
  photos INTEGER NOT NULL DEFAULT 0,
  messages INTEGER NOT NULL DEFAULT 0,
  calls INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (user_id, day)
);
-- Piano per email (regali e, poi, abbonamenti): 'premium' fino a `until`. Senza riga = gratuito.
CREATE TABLE IF NOT EXISTS ai_plans (
  email TEXT PRIMARY KEY,
  plan TEXT NOT NULL,
  until INTEGER NOT NULL,
  note TEXT
);
-- Consenso esplicito a mandare i dati ai fornitori di AI (versione del testo e quando)
CREATE TABLE IF NOT EXISTS ai_consent (
  user_id TEXT PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
  version INTEGER NOT NULL,
  at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS ai_provider_usage (
  day TEXT NOT NULL,
  provider TEXT NOT NULL,
  requests INTEGER NOT NULL DEFAULT 0,
  tokens INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (day, provider)
);

CREATE TABLE IF NOT EXISTS ai_provider_live (
  provider TEXT PRIMARY KEY,
  at INTEGER NOT NULL,
  status INTEGER NOT NULL,
  remaining_requests INTEGER,
  remaining_tokens INTEGER,
  reset_requests TEXT,
  retry_after INTEGER
);
