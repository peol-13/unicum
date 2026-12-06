# UNICUM MCP

Server [MCP](https://modelcontextprotocol.io) che fa leggere i dati di UNICUM alla tua AI (Claude, ChatGPT, …) e le
fa aggiungere e modificare dati, che l'app applica da sola. È un Cloudflare Worker con un database D1.

```
app UNICUM ──/api/sync──▶  Worker + D1  ◀──/mcp (OAuth)── la tua AI
           ◀──richieste──
```

- **Un utente per installazione**, senza account: all'attivazione l'app chiede un token (`/api/register`); sul server
  resta solo la sua impronta.
- L'app manda una **copia** dei dati (solo le differenze; una copia completa a settimana).
- **Collegare un'AI**: si aggiunge `https://<worker>/mcp` come connettore. L'AI apre la pagina di UNICUM
  (`/authorize`), che aspetta la conferma dall'app: bottone "Apri UNICUM" (App Link `/collega/<id>`), QR dello stesso
  link dal computer, oppure il codice di 8 caratteri mostrato dall'app. Poi OAuth 2.1 normale (PKCE S256, token di
  un'ora firmati, refresh che cambia a ogni uso). Client da documento pubblico (CIMD) o registrati da soli (DCR).
- Permessi: `leggi` e `proponi` (l'app può collegare un'AI in sola lettura).
- L'AI legge con `panoramica`, `giorni`, `allenamenti`, `allenamento`, `programma`, `piano_pasti`, `richieste`,
  `cerca_alimenti` (alimenti mandati dall'app, poi Open Food Facts: al servizio va solo il nome del cibo); le
  scritture (`aggiungi_sedute`, `modifica_seduta`, `elimina_seduta`, `aggiungi_pasti`, `imposta_piano_pasti`,
  `sensazioni_allenamento`) sono **richieste** che l'app applica alla sincronizzazione; aspettano conferma solo
  `elimina_seduta` e le modifiche a un programma che viene da Notion.
- Protocollo MCP 2026-07-28 (senza handshake, `server/discover`) e quello vecchio (`initialize`, fino a 2025-11-25).
- Gestione dall'app: AI collegate (`/api/links`), scollega una (`DELETE /api/links/<id>`), **scollega e cancella**
  (`DELETE /api/account`: dati, richieste, collegamenti, utente).
- Pulizia ogni notte: utenti senza invii da 30 giorni, giorni oltre i 450, codici scaduti; tetto di 25 MB per utente.
- Nessun token di Notion, nessun identificativo del telefono, log senza dati.

## Prova in locale

```bash
npm install
cp .dev.vars.example .dev.vars
npm run db:local
npx wrangler dev --port 8788      # la 8787 può essere occupata dal prototipo
npm test -- http://127.0.0.1:8788 # in un altro terminale
```

## Pubblicazione (solo con l'ok dell'utente)

È un Worker diverso dal prototipo (`unicum-ai`, non `unicum-mcp`): pubblicarlo non tocca quello in uso.

```bash
npx wrangler login
npx wrangler d1 create unicum-ai --jurisdiction eu   # copia database_id in wrangler.toml (non committarlo)
npm run db:remote
npx wrangler secret put TOKEN_KEY         # 48+ caratteri casuali
npx wrangler secret put APP_CERT_SHA256   # impronta SHA-256 della firma dell'APK (per l'App Link)
npm run deploy
```

## Stato

Server per tutti scritto, provato in locale e pubblicato per la prova su `https://unicum-ai.unicum-mcp.workers.dev`
(4/12/2026; i 64 controlli di `smoke.mjs` passano anche lì). App 1.5 (pagina "La tua AI", App Link, consenso) sul
telefono dello sviluppatore, firma di debug in `APP_CERT_SHA256`. Mancano: l'informativa, l'impronta della firma di
release, una prova con un client CIMD vero (Claude).
