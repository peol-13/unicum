# UNICUM MCP

Server [MCP](https://modelcontextprotocol.io) che fa leggere e scrivere i dati di UNICUM alla tua AI (Claude,
ChatGPT, …). È un Cloudflare Worker con un database D1.

```
app UNICUM ──/api/sync──▶  Worker + D1  ◀──/mcp/<segreto>── la tua AI
           ◀──richieste──
```

- L'app manda una **copia** dei dati: all'apertura, quando la aggiorni a mano e dal lavoro in background. La copia
  completa (400 giorni) parte al massimo ogni 6 ore; le altre volte solo gli ultimi 14 giorni.
- L'AI legge con gli strumenti `panoramica`, `giorni`, `allenamenti`, `allenamento`, `programma`, `piano_pasti`, `richieste`.
- Le scritture (`aggiungi_sedute`, `modifica_seduta`, `elimina_seduta`, `aggiungi_pasti`, `imposta_piano_pasti`,
  `sensazioni_allenamento`) sono **richieste**: l'app le mostra e si applicano solo se le accetti.
- Se il programma veniva da Notion, la prima richiesta sul programma accettata copia nell'app tutte le sedute di
  Notion (con gli stessi id) e scollega Notion.
- Nessun token di Notion, nessun identificativo del telefono: solo i dati che servono all'AI.

## Prova in locale

```bash
npm install
cp .dev.vars.example .dev.vars
npm run db:local
npm run dev          # http://127.0.0.1:8787
npm test             # in un altro terminale
```

## Pubblicazione

```bash
npx wrangler login
npx wrangler d1 create unicum-mcp --location weur   # copia database_id in wrangler.toml
npm run db:remote
npx wrangler secret put APP_TOKEN
npx wrangler secret put MCP_SECRET
npm run deploy
```

Nell'app: `mcp_url` (indirizzo del Worker) e `mcp_token` (= `APP_TOKEN`) in `codice/personal.properties`.
In Claude: Impostazioni → Connettori → Aggiungi connettore personalizzato → `https://<worker>/mcp/<MCP_SECRET>`.

## Stato

Prototipo per un solo utente (versione 1.5). Per aprirlo a tutti mancano: login OAuth al posto dell'indirizzo
segreto, un utente per collegamento (`owner`), consenso nell'app, "scollega e cancella", informativa aggiornata.
