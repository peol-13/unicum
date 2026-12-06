// Pagine web del collegamento, nelle 6 lingue dell'app: la pagina che si apre dall'AI (/authorize), quella che
// compare se il link non apre l'app (/collega/<id>) e gli errori. Nessuno script esterno; non si apre in un frame.

import { renderSVG } from "uqr";

const LANGS = ["it", "en", "es", "fr", "de", "pt"] as const;
type Lang = (typeof LANGS)[number];

type Key =
  | "title" | "intro" | "introRead" | "open" | "qr" | "codeIntro" | "code" | "connect" | "waiting" | "done" | "denied"
  | "expired" | "inApp" | "wrong" | "tooMany" | "back" | "warn" | "invalid" | "linkTitle" | "linkBody" | "notFound";

const T: Record<Key, Record<Lang, string>> = {
  title: {
    it: "Collega %s a UNICUM", en: "Connect %s to UNICUM", es: "Conecta %s a UNICUM",
    fr: "Connecter %s à UNICUM", de: "%s mit UNICUM verbinden", pt: "Conectar %s ao UNICUM",
  },
  intro: {
    it: "%s potrà leggere i tuoi dati di UNICUM e aggiungere o modificare dati nell'app. Conferma dal telefono.",
    en: "%s will be able to read your UNICUM data and add or change data in the app. Confirm on your phone.",
    es: "%s podrá leer tus datos de UNICUM y añadir o modificar datos en la app. Confirma desde el móvil.",
    fr: "%s pourra lire tes données UNICUM et ajouter ou modifier des données dans l'app. Confirme sur ton téléphone.",
    de: "%s kann deine UNICUM-Daten lesen und Daten in der App hinzufügen oder ändern. Bestätige auf deinem Handy.",
    pt: "%s poderá ler seus dados do UNICUM e adicionar ou alterar dados no app. Confirme no celular.",
  },
  introRead: {
    it: "%s potrà leggere i tuoi dati di UNICUM. Conferma dal telefono.",
    en: "%s will be able to read your UNICUM data. Confirm on your phone.",
    es: "%s podrá leer tus datos de UNICUM. Confirma desde el móvil.",
    fr: "%s pourra lire tes données UNICUM. Confirme sur ton téléphone.",
    de: "%s kann deine UNICUM-Daten lesen. Bestätige auf deinem Handy.",
    pt: "%s poderá ler seus dados do UNICUM. Confirme no celular.",
  },
  open: { it: "Apri UNICUM", en: "Open UNICUM", es: "Abrir UNICUM", fr: "Ouvrir UNICUM", de: "UNICUM öffnen", pt: "Abrir o UNICUM" },
  qr: {
    it: "Sul computer? Inquadra il codice con la fotocamera del telefono.",
    en: "On a computer? Scan the code with your phone's camera.",
    es: "¿En el ordenador? Escanea el código con la cámara del móvil.",
    fr: "Sur un ordinateur ? Scanne le code avec l'appareil photo du téléphone.",
    de: "Am Computer? Scanne den Code mit der Kamera deines Handys.",
    pt: "No computador? Escaneie o código com a câmera do celular.",
  },
  codeIntro: {
    it: "Oppure: in UNICUM apri Profilo → La tua AI → Mostra codice, e scrivilo qui.",
    en: "Or: in UNICUM open Profile → Your AI → Show code, and type it here.",
    es: "O bien: en UNICUM abre Perfil → Tu IA → Mostrar código, y escríbelo aquí.",
    fr: "Ou : dans UNICUM ouvre Profil → Ton IA → Afficher le code, et saisis-le ici.",
    de: "Oder: Öffne in UNICUM Profil → Deine KI → Code anzeigen und gib ihn hier ein.",
    pt: "Ou: no UNICUM abra Perfil → Sua IA → Mostrar código e digite aqui.",
  },
  code: { it: "Codice", en: "Code", es: "Código", fr: "Code", de: "Code", pt: "Código" },
  connect: { it: "Collega", en: "Connect", es: "Conectar", fr: "Connecter", de: "Verbinden", pt: "Conectar" },
  waiting: {
    it: "In attesa della conferma…", en: "Waiting for confirmation…", es: "Esperando la confirmación…",
    fr: "En attente de confirmation…", de: "Warte auf Bestätigung…", pt: "Aguardando a confirmação…",
  },
  done: {
    it: "Fatto: torno a %s…", en: "Done: going back to %s…", es: "Listo: volviendo a %s…",
    fr: "C'est fait : retour à %s…", de: "Fertig: zurück zu %s…", pt: "Pronto: voltando para %s…",
  },
  inApp: {
    it: "Fatto: continua nell'app di %s. Puoi chiudere questa pagina.",
    en: "Done: continue in the %s app. You can close this page.",
    es: "Listo: sigue en la app de %s. Puedes cerrar esta página.",
    fr: "C'est fait : continue dans l'app %s. Tu peux fermer cette page.",
    de: "Fertig: Mach in der %s-App weiter. Du kannst diese Seite schließen.",
    pt: "Pronto: continue no app do %s. Você pode fechar esta página.",
  },
  denied: {
    it: "Collegamento rifiutato.", en: "Connection declined.", es: "Conexión rechazada.",
    fr: "Connexion refusée.", de: "Verbindung abgelehnt.", pt: "Conexão recusada.",
  },
  expired: {
    it: "Richiesta scaduta: ricomincia da %s.", en: "Request expired: start again from %s.",
    es: "Solicitud caducada: vuelve a empezar desde %s.", fr: "Demande expirée : recommence depuis %s.",
    de: "Anfrage abgelaufen: starte erneut in %s.", pt: "Pedido expirado: comece de novo pelo %s.",
  },
  wrong: {
    it: "Codice sbagliato o scaduto.", en: "Wrong or expired code.", es: "Código incorrecto o caducado.",
    fr: "Code erroné ou expiré.", de: "Falscher oder abgelaufener Code.", pt: "Código errado ou expirado.",
  },
  tooMany: {
    it: "Troppi tentativi: ricomincia da %s.", en: "Too many attempts: start again from %s.",
    es: "Demasiados intentos: vuelve a empezar desde %s.", fr: "Trop d'essais : recommence depuis %s.",
    de: "Zu viele Versuche: starte erneut in %s.", pt: "Tentativas demais: comece de novo pelo %s.",
  },
  back: {
    it: "Al termine si torna a: %s", en: "Afterwards you go back to: %s", es: "Al terminar se vuelve a: %s",
    fr: "Ensuite, retour à : %s", de: "Danach geht es zurück zu: %s", pt: "Depois você volta para: %s",
  },
  warn: {
    it: "Conferma solo se il collegamento l'hai appena avviato tu. Non usare link, QR o codici ricevuti da altri.",
    en: "Only confirm if you just started this yourself. Never use links, QR codes or codes sent by someone else.",
    es: "Confirma solo si acabas de iniciarlo tú. No uses enlaces, QR ni códigos que te envíe otra persona.",
    fr: "Ne confirme que si tu viens de lancer cette connexion toi-même. N'utilise jamais de liens, QR ou codes envoyés par d'autres.",
    de: "Bestätige nur, wenn du die Verbindung gerade selbst gestartet hast. Nutze keine Links, QR-Codes oder Codes von anderen.",
    pt: "Confirme só se foi você que acabou de iniciar. Não use links, QR ou códigos enviados por outras pessoas.",
  },
  invalid: {
    it: "Richiesta di collegamento non valida", en: "Invalid connection request", es: "Solicitud de conexión no válida",
    fr: "Demande de connexion non valide", de: "Ungültige Verbindungsanfrage", pt: "Pedido de conexão inválido",
  },
  linkTitle: {
    it: "Apri questo link sul telefono", en: "Open this link on your phone", es: "Abre este enlace en el móvil",
    fr: "Ouvre ce lien sur ton téléphone", de: "Öffne diesen Link auf deinem Handy", pt: "Abra este link no celular",
  },
  linkBody: {
    it: "Serve il telefono con UNICUM 1.5 o successiva. Se l'app non si apre, aggiornala oppure usa il codice nella pagina di collegamento.",
    en: "You need the phone with UNICUM 1.5 or later. If the app doesn't open, update it or use the code on the connection page.",
    es: "Necesitas el móvil con UNICUM 1.5 o posterior. Si la app no se abre, actualízala o usa el código en la página de conexión.",
    fr: "Il faut le téléphone avec UNICUM 1.5 ou plus récent. Si l'app ne s'ouvre pas, mets-la à jour ou utilise le code sur la page de connexion.",
    de: "Du brauchst das Handy mit UNICUM 1.5 oder neuer. Öffnet sich die App nicht, aktualisiere sie oder nutze den Code auf der Verbindungsseite.",
    pt: "É preciso o celular com UNICUM 1.5 ou mais recente. Se o app não abrir, atualize-o ou use o código na página de conexão.",
  },
  notFound: {
    it: "Questo link non è più valido.", en: "This link is no longer valid.", es: "Este enlace ya no es válido.",
    fr: "Ce lien n'est plus valide.", de: "Dieser Link ist nicht mehr gültig.", pt: "Este link não é mais válido.",
  },
};

export function pickLang(request: Request): Lang {
  const header = request.headers.get("Accept-Language") ?? "";
  for (const part of header.split(",")) {
    const code = part.trim().slice(0, 2).toLowerCase();
    if ((LANGS as readonly string[]).includes(code)) return code as Lang;
  }
  return "en";
}

function esc(s: string): string {
  return s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]!);
}

function t(lang: Lang, key: Key, arg = ""): string {
  return esc(T[key][lang]).replace("%s", `<b>${esc(arg)}</b>`);
}

/** Testo semplice (per gli script della pagina, già in JSON). */
function plain(lang: Lang, key: Key, arg = ""): string {
  return T[key][lang].replace("%s", arg);
}

const STYLE = `
:root{--bg:#F9F6EF;--text:#0B2F34;--muted:#4d6a6e;--primary:#045F6A;--on:#fff;--card:#fff;--line:rgba(11,47,52,.14)}
@media (prefers-color-scheme:dark){:root{--bg:#0B2F34;--text:#F9F6EF;--muted:#A7D8D3;--primary:#3FA7A3;--on:#0B2F34;--card:#123c42;--line:rgba(249,246,239,.16)}}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);font-family:system-ui,-apple-system,"Segoe UI",sans-serif;line-height:1.5}
main{max-width:460px;margin:0 auto;padding:32px 16px 48px}h1{font-size:24px;font-weight:600;margin:0 0 12px}
p{margin:0 0 14px}.muted{color:var(--muted);font-size:14px}.card{background:var(--card);border:1px solid var(--line);border-radius:18px;padding:18px;margin:18px 0}
.btn{display:block;width:100%;text-align:center;background:var(--primary);color:var(--on);border:0;border-radius:999px;padding:14px;font:inherit;font-weight:600;text-decoration:none;cursor:pointer}
.qr{display:flex;justify-content:center;margin:8px 0 4px}.qr svg{width:200px;height:200px;background:#fff;padding:10px;border-radius:12px}
form{display:flex;gap:8px}input{flex:1;min-width:0;font:inherit;font-size:18px;letter-spacing:2px;text-transform:uppercase;padding:12px;border-radius:12px;border:1px solid var(--line);background:var(--bg);color:var(--text)}
form .btn{width:auto;padding:12px 18px}#msg{min-height:24px;font-weight:500}.brand{font-weight:600;letter-spacing:3px;color:var(--primary);font-size:13px;margin-bottom:18px}
@media (min-width:700px){.only-phone{display:none}}@media (max-width:699px){.only-pc{display:none}}`;

export const PAGE_HEADERS = {
  "Content-Type": "text/html; charset=utf-8",
  "X-Frame-Options": "DENY",
  "Referrer-Policy": "no-referrer",
  "Cache-Control": "no-store",
  "X-Content-Type-Options": "nosniff",
};

function html(lang: Lang, title: string, body: string, nonce?: string): Response {
  const csp = `default-src 'none'; style-src 'unsafe-inline'; img-src data:; connect-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'${nonce ? `; script-src 'nonce-${nonce}'` : ""}`;
  const doc = `<!doctype html><html lang="${lang}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex"><title>${esc(title)}</title><style>${STYLE}</style></head><body><main><div class="brand">UNICUM</div>${body}</main></body></html>`;
  return new Response(doc, { headers: { ...PAGE_HEADERS, "Content-Security-Policy": csp } });
}

export function errorPage(request: Request, detail: string, status = 400): Response {
  const lang = pickLang(request);
  const r = html(lang, T.invalid[lang], `<h1>${esc(T.invalid[lang])}</h1><p class="muted">${esc(detail)}</p>`);
  return new Response(r.body, { status, headers: r.headers });
}

export function linkFallbackPage(request: Request, valid: boolean): Response {
  const lang = pickLang(request);
  return valid
    ? html(lang, T.linkTitle[lang], `<h1>${esc(T.linkTitle[lang])}</h1><p>${esc(T.linkBody[lang])}</p>`)
    : html(lang, T.notFound[lang], `<h1>${esc(T.notFound[lang])}</h1>`);
}

/**
 * Pagina di collegamento: bottone "Apri UNICUM" (telefono, App Link), QR dello stesso link (computer) e codice di
 * riserva. Chiede ogni 2 secondi com'è andata e, appena l'app conferma, torna all'AI.
 */
export function authorizePage(
  request: Request,
  p: { id: string; pageKey: string; clientName: string; redirectHost: string; readOnly: boolean; appLink: string; expiresInSeconds: number }
): Response {
  const lang = pickLang(request);
  const nonce = crypto.randomUUID().replace(/-/g, "");
  const qr = renderSVG(p.appLink, { ecc: "M", border: 0, whiteColor: "#ffffff", blackColor: "#0B2F34" });
  const msgs = {
    waiting: plain(lang, "waiting"),
    done: plain(lang, "done", p.clientName),
    denied: plain(lang, "denied"),
    expired: plain(lang, "expired", p.clientName),
    inApp: plain(lang, "inApp", p.clientName),
    wrong: plain(lang, "wrong"),
    tooMany: plain(lang, "tooMany", p.clientName),
  };
  const body = `
<h1>${t(lang, "title", p.clientName)}</h1>
<p>${t(lang, p.readOnly ? "introRead" : "intro", p.clientName)}</p>
<a class="btn only-phone" href="${esc(p.appLink + "?m=1")}">${esc(T.open[lang])}</a>
<div class="card only-pc"><div class="qr">${qr}</div><p class="muted" style="text-align:center;margin:8px 0 0">${esc(T.qr[lang])}</p></div>
<div class="card"><p class="muted">${esc(T.codeIntro[lang])}</p>
<form id="f"><input id="c" name="code" autocomplete="one-time-code" maxlength="10" placeholder="${esc(T.code[lang])}" aria-label="${esc(T.code[lang])}"><button class="btn" type="submit">${esc(T.connect[lang])}</button></form></div>
<p id="msg" role="status">${esc(T.waiting[lang])}</p>
<p class="muted">${t(lang, "back", p.redirectHost)}</p>
<p class="muted">${esc(T.warn[lang])}</p>
<script nonce="${nonce}">
(function(){
var id=${JSON.stringify(p.id)},k=${JSON.stringify(p.pageKey)},M=${JSON.stringify(msgs)},msg=document.getElementById("msg"),stop=false;
function show(s){msg.textContent=s}
function handle(j){
  if(!j)return;
  if(j.status==="done"){stop=true;show(j.redirect.indexOf("error=access_denied")>=0?M.denied:M.done);setTimeout(function(){location.href=j.redirect},600);}
  else if(j.status==="app"){stop=true;show(M.inApp);}
  else if(j.status==="expired"){stop=true;show(M.expired);}
}
function poll(){
  if(stop)return;
  fetch("/collega/stato",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({id:id,k:k})})
    .then(function(r){return r.json()}).then(handle).catch(function(){}).finally(function(){if(!stop)setTimeout(poll,2000)});
}
document.getElementById("f").addEventListener("submit",function(e){
  e.preventDefault();
  var code=document.getElementById("c").value;
  fetch("/collega/codice",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({id:id,k:k,code:code})})
    .then(function(r){return r.json()}).then(function(j){
      if(j.result==="wrong")show(M.wrong);else if(j.result==="too_many"){stop=true;show(M.tooMany);}
      else if(j.result==="expired"){stop=true;show(M.expired);}else show(M.waiting);
    }).catch(function(){});
});
setTimeout(poll,1500);
})();
</script>`;
  return html(lang, T.title[lang].replace("%s", p.clientName), body, nonce);
}
