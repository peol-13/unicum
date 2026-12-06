-- Dati che l'app UNICUM manda al server (una copia, aggiornata a ogni sincronizzazione) e richieste di scrittura
-- dell'AI, che l'app applica solo dopo la conferma dell'utente. `owner` = l'utente (un'installazione dell'app).

-- ---- utenti e collegamenti ----

-- Un utente = un'installazione dell'app che ha attivato "La tua AI". Nessun nome né email: solo un id casuale e
-- l'impronta (SHA-256) del token con cui l'app manda i dati.
CREATE TABLE IF NOT EXISTS users (
  owner TEXT PRIMARY KEY,
  token_hash TEXT NOT NULL UNIQUE,
  created_at INTEGER NOT NULL,
  last_seen_at INTEGER NOT NULL,    -- ultimo invio dell'app: dopo 30 giorni fermo l'utente si cancella da solo
  blocked INTEGER NOT NULL DEFAULT 0 -- 1 = oltre il tetto di spazio
);

-- Client OAuth (le AI): registrati da soli (DCR) o letti dal loro documento pubblico (CIMD, id = indirizzo https).
CREATE TABLE IF NOT EXISTS oauth_clients (
  client_id TEXT PRIMARY KEY,
  kind TEXT NOT NULL,               -- dcr, cimd
  name TEXT NOT NULL,
  redirect_uris TEXT NOT NULL,      -- JSON
  created_at INTEGER NOT NULL,
  fetched_at INTEGER NOT NULL
);

-- Una richiesta di collegamento aperta dalla pagina /authorize: aspetta la conferma dall'app (App Link o QR) oppure
-- il codice mostrato dall'app. Dura 5 minuti e si usa una volta.
CREATE TABLE IF NOT EXISTS link_requests (
  id TEXT PRIMARY KEY,              -- va nel link che apre l'app
  page_key TEXT NOT NULL,           -- solo la pagina lo conosce: serve a ritirare il codice OAuth
  client_id TEXT NOT NULL,
  client_name TEXT NOT NULL,
  redirect_uri TEXT NOT NULL,
  state TEXT,
  code_challenge TEXT NOT NULL,
  scope TEXT NOT NULL,
  resource TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  status TEXT NOT NULL,             -- pending, approved, denied, done (ritorno dalla pagina), app (ritorno fatto dall'app)
  owner TEXT,
  granted_scope TEXT,
  attempts INTEGER NOT NULL DEFAULT 0
);

-- Codice di riserva mostrato dall'app ("Mostra codice"), da scrivere nella pagina di collegamento.
CREATE TABLE IF NOT EXISTS pair_codes (
  code_hash TEXT PRIMARY KEY,
  owner TEXT NOT NULL,
  expires_at INTEGER NOT NULL
);

-- Codici OAuth (authorization code): una volta sola, pochi minuti.
CREATE TABLE IF NOT EXISTS auth_codes (
  code_hash TEXT PRIMARY KEY,
  owner TEXT NOT NULL,
  client_id TEXT NOT NULL,
  client_name TEXT NOT NULL,
  redirect_uri TEXT NOT NULL,
  code_challenge TEXT NOT NULL,
  scope TEXT NOT NULL,
  resource TEXT NOT NULL,
  expires_at INTEGER NOT NULL
);

-- Un'AI collegata a un utente. Il token di accesso è firmato e dura un'ora; il refresh token (solo l'impronta)
-- cambia a ogni uso. Togliere la riga = scollegare quell'AI.
CREATE TABLE IF NOT EXISTS grants (
  id TEXT PRIMARY KEY,
  owner TEXT NOT NULL,
  client_id TEXT NOT NULL,
  client_name TEXT NOT NULL,
  scope TEXT NOT NULL,
  resource TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  last_used_at INTEGER NOT NULL,
  refresh_hash TEXT NOT NULL UNIQUE,
  refresh_expires_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS grants_owner ON grants (owner);

-- ---- dati ----

CREATE TABLE IF NOT EXISTS meta (
  owner TEXT NOT NULL,
  key TEXT NOT NULL,          -- profile, plan, mealPlan, goals, shoes, sync
  json TEXT NOT NULL,
  updated_at INTEGER NOT NULL,
  PRIMARY KEY (owner, key)
);

CREATE TABLE IF NOT EXISTS days (
  owner TEXT NOT NULL,
  date TEXT NOT NULL,         -- yyyy-MM-dd
  json TEXT NOT NULL,         -- pasti, bevande, attività, sonno, metriche, bilancio del giorno
  PRIMARY KEY (owner, date)
);

CREATE TABLE IF NOT EXISTS workouts (
  owner TEXT NOT NULL,
  id TEXT NOT NULL,           -- id della sessione di Health Connect (o dell'attività a mano)
  date TEXT NOT NULL,
  sport TEXT,
  summary TEXT NOT NULL,      -- riepilogo per gli elenchi
  json TEXT NOT NULL,         -- dettaglio completo (parziali, zone FC, ripetute, sensazioni, esercizi)
  PRIMARY KEY (owner, id)
);
CREATE INDEX IF NOT EXISTS workouts_date ON workouts (owner, date);

CREATE TABLE IF NOT EXISTS writes (
  owner TEXT NOT NULL,
  id TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  kind TEXT NOT NULL,         -- add_planned, update_planned, delete_planned, add_meals, set_meal_plan, workout_feedback
  json TEXT NOT NULL,
  status TEXT NOT NULL,       -- pending, applied, rejected
  result TEXT,
  done_at INTEGER,
  PRIMARY KEY (owner, id)
);
CREATE INDEX IF NOT EXISTS writes_status ON writes (owner, status);
