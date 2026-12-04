-- Dati che l'app UNICUM manda al server (una copia, aggiornata a ogni sincronizzazione) e richieste di scrittura
-- dell'AI, che l'app applica solo dopo la conferma dell'utente. `owner` separa gli utenti (nel prototipo uno solo).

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
