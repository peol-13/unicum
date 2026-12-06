package io.github.peol13.unicum.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.peol13.unicum.data.McpLink
import io.github.peol13.unicum.data.McpLinkInfo
import io.github.peol13.unicum.data.McpSync
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.ui.components.CardHeader
import io.github.peol13.unicum.ui.components.DeleteRed
import io.github.peol13.unicum.ui.components.UnicumButton
import io.github.peol13.unicum.ui.components.UnicumCard
import io.github.peol13.unicum.ui.components.UnicumDialog
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumOnPrimary
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** App di Claude per Android: "Collega Claude" la apre dopo aver copiato l'indirizzo. */
private const val CLAUDE_PACKAGE = "com.anthropic.claude"
private const val CLAUDE_CONNECTORS = "https://claude.ai/customize/connectors"

private fun Context.activity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private fun copyConnectorUrl(context: Context) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("UNICUM", McpSync.connectorUrl))
    Toast.makeText(context, tr("Indirizzo copiato"), Toast.LENGTH_SHORT).show()
}

/** Copia l'indirizzo e apre l'app di Claude (o la pagina dei connettori sul web, se l'app non c'è). */
private fun openClaude(context: Context) {
    copyConnectorUrl(context)
    val launch = context.packageManager.getLaunchIntentForPackage(CLAUDE_PACKAGE)
    if (launch != null) context.startActivity(launch) else openUrl(context, CLAUDE_CONNECTORS)
}

private fun dateOf(millis: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM, io.github.peol13.unicum.i18n.I18n.locale).format(Date(millis))

/** Il testo del consenso: cosa parte, dove va, chi lo legge, come si cancella. */
@Composable
private fun ConsentText() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            tr("UNICUM manda una copia dei tuoi dati a un server di UNICUM (Cloudflare, in Europa). La tua AI li legge da lì quando glielo chiedi."),
            color = UnicumDark, style = UnicumType.Body
        )
        listOf(
            tr("Cosa parte: profilo (sesso, età, peso, altezza, obiettivi), pasti, bevande, attività, sonno, HRV e altre misure, allenamenti con parziali e zone del battito, programma, piano dei pasti, scarpe, note. Non partono nome, email, percorsi GPS né il token di Notion."),
            tr("Chi li legge: solo le AI che colleghi tu. L'AI tiene quello che legge secondo le sue regole."),
            tr("Quello che l'AI aggiunge o cambia entra nell'app da solo, e puoi correggerlo a mano. Ti chiede conferma solo per togliere qualcosa."),
            tr("Puoi scollegare e cancellare tutto quando vuoi. Dopo 30 giorni senza invii i dati si cancellano da soli.")
        ).forEach { Text("• $it", color = UnicumDark.copy(alpha = .85f), style = UnicumType.Detail) }
    }
}

/** Consenso con casella (spenta di partenza) e "Attiva". [onActive] = attivato con successo. */
@Composable
private fun ConsentBlock(button: String, onActive: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var agreed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    ConsentText()
    Row(
        Modifier.fillMaxWidth().clickable { agreed = !agreed },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = agreed, onCheckedChange = { agreed = it },
            colors = CheckboxDefaults.colors(checkedColor = UnicumPrimary, checkmarkColor = UnicumOnPrimary)
        )
        Text(
            tr("Acconsento all'invio dei miei dati, anche sulla salute, al server di UNICUM per collegare la mia AI."),
            color = UnicumDark, style = UnicumType.Detail
        )
    }
    TextButton(onClick = { openUrl(context, ProjectLinks.PRIVACY) }) {
        Text(tr("Informativa sulla privacy"), color = UnicumPrimary)
    }
    problem?.let { Text(tr("Non attivata: %s", it), color = DeleteRed, style = UnicumType.Detail) }
    UnicumButton(button, enabled = agreed && !busy, onClick = {
        busy = true
        problem = null
        scope.launch {
            val p = McpSync.activate(context)
            busy = false
            if (p == null) {
                onActive()
                launch { McpSync.sync(context, force = true) }
            } else problem = p
        }
    })
}

/** Profilo → La tua AI. */
@Composable
fun YourAiPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { McpSync.init(context) }

    if (!McpSync.enabled) {
        UnicumCard {
            CardHeader(Icons.Rounded.AutoAwesome, tr("Collega la tua AI"))
            Spacer(Modifier.height(10.dp))
            Text(
                tr("Chiedi a Claude (o a un'altra AI) di leggere i tuoi dati, trovare legami tra sonno, cibo e allenamenti e proporti programma e pasti."),
                color = UnicumDark, style = UnicumType.Body
            )
            Spacer(Modifier.height(12.dp))
            ConsentBlock(tr("Attiva")) {}
        }
        return
    }

    var links by remember { mutableStateOf<List<McpLink>?>(null) }
    var linksError by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var code by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var codeError by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    var syncing by remember { mutableStateOf(false) }

    LaunchedEffect(refresh) {
        McpSync.links(context)
            .onSuccess { links = it; linksError = null }
            .onFailure { linksError = it.message }
    }
    // Il codice vale 10 minuti: il conto alla rovescia lo toglie quando scade
    LaunchedEffect(code) {
        val c = code ?: return@LaunchedEffect
        var left = c.second
        while (left > 0) {
            delay(1000); left--
            code = c.first to left
        }
        code = null
    }

    UnicumCard {
        CardHeader(Icons.Rounded.Link, tr("Collega Claude"))
        Spacer(Modifier.height(10.dp))
        Text(
            tr("1. Tocca il pulsante: l'indirizzo di UNICUM si copia e si apre Claude.\n2. In Claude: Connettori → Aggiungi connettore personalizzato → incolla l'indirizzo → Collega.\n3. Si apre la pagina di UNICUM: tocca «Apri UNICUM» e consenti."),
            color = UnicumDark, style = UnicumType.Detail
        )
        Spacer(Modifier.height(12.dp))
        UnicumButton(tr("Collega Claude"), onClick = { openClaude(context) })
        Spacer(Modifier.height(10.dp))
        Text(tr("Indirizzo da incollare (anche in altre AI):"), color = UnicumDark.copy(alpha = .7f), style = UnicumType.Caption)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(McpSync.connectorUrl, color = UnicumDark, style = UnicumType.Detail, modifier = Modifier.weight(1f))
            TextButton(onClick = { copyConnectorUrl(context) }) { Text(tr("Copia"), color = UnicumPrimary) }
        }
        Text(
            tr("Colleghi dal computer? Nella pagina di UNICUM inquadra il QR con il telefono, oppure scrivi lì il codice."),
            color = UnicumDark.copy(alpha = .7f), style = UnicumType.Caption
        )
        val c = code
        if (c != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                c.first.chunked(4).joinToString(" "), color = UnicumDark, fontSize = 28.sp,
                fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp
            )
            Text(
                tr("Scrivilo nella pagina di collegamento. Scade tra %d:%s.", c.second / 60, "%02d".format(c.second % 60)),
                color = UnicumDark.copy(alpha = .7f), style = UnicumType.Caption
            )
            Text(tr("Non dettarlo a nessuno: chi lo ha collega la sua AI ai tuoi dati."), color = UnicumDark.copy(alpha = .7f), style = UnicumType.Caption)
        } else {
            TextButton(onClick = {
                codeError = null
                scope.launch {
                    McpSync.pairCode(context).onSuccess { code = it }.onFailure { codeError = it.message }
                }
            }) { Text(tr("Mostra codice"), color = UnicumPrimary) }
        }
        codeError?.let { Text(it, color = DeleteRed, style = UnicumType.Caption) }
    }

    Spacer(Modifier.height(12.dp))
    UnicumCard {
        CardHeader(Icons.Rounded.AutoAwesome, tr("AI collegate"), action = tr("Aggiorna"), onAction = { refresh++ })
        Spacer(Modifier.height(8.dp))
        val list = links
        when {
            linksError != null && list == null -> Text(tr("Non riesco a leggere l'elenco: %s", linksError ?: ""), color = UnicumDark.copy(alpha = .7f), style = UnicumType.Detail)
            list == null -> Text(tr("Caricamento…"), color = UnicumDark.copy(alpha = .7f), style = UnicumType.Detail)
            list.isEmpty() -> Text(tr("Nessuna AI collegata."), color = UnicumDark.copy(alpha = .7f), style = UnicumType.Detail)
            else -> list.forEach { l ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(l.client, color = UnicumDark, style = UnicumType.Emphasis, fontWeight = FontWeight.Medium)
                        Text(
                            (if (l.canPropose) tr("Legge e propone modifiche") else tr("Solo lettura")) + " · " + tr("dal %s", dateOf(l.createdAt)),
                            color = UnicumDark.copy(alpha = .7f), style = UnicumType.Caption
                        )
                    }
                    TextButton(onClick = {
                        scope.launch { McpSync.revoke(context, l.id); refresh++ }
                    }) { Text(tr("Scollega"), color = DeleteRed) }
                }
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    UnicumCard {
        CardHeader(Icons.Rounded.Sync, tr("Dati inviati"))
        Spacer(Modifier.height(8.dp))
        Text(
            if (McpSync.lastSyncMillis > 0) tr("Ultimo invio: %s", DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, io.github.peol13.unicum.i18n.I18n.locale).format(Date(McpSync.lastSyncMillis)))
            else tr("Ancora nessun invio."),
            color = UnicumDark, style = UnicumType.Detail
        )
        McpSync.error?.let { Text(tr("Ultimo errore: %s", it), color = DeleteRed, style = UnicumType.Caption) }
        Text(
            tr("L'app manda i dati quando la apri e ogni tanto in background: l'AI vede quelli dell'ultimo invio."),
            color = UnicumDark.copy(alpha = .7f), style = UnicumType.Caption
        )
        TextButton(enabled = !syncing, onClick = {
            syncing = true
            scope.launch { McpSync.sync(context, force = true); syncing = false }
        }) { Text(if (syncing) tr("Invio…") else tr("Invia ora"), color = UnicumPrimary) }
    }

    Spacer(Modifier.height(12.dp))
    TextButton(onClick = { confirmDelete = true }) { Text(tr("Scollega e cancella"), color = DeleteRed) }
    Text(
        tr("Scollega tutte le AI e cancella dal server i tuoi dati e le richieste. Sul telefono non cambia niente."),
        color = UnicumDark.copy(alpha = .7f), style = UnicumType.Caption
    )
    deleteError?.let { Text(tr("Non riuscito: %s", it), color = DeleteRed, style = UnicumType.Caption) }

    if (confirmDelete) UnicumDialog(onDismiss = { confirmDelete = false }) {
        Text(tr("Scollegare e cancellare?"), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
        Text(
            tr("Le AI collegate non potranno più leggere i tuoi dati e il server li cancella. Quello che un'AI ha già letto resta nelle sue chat."),
            color = UnicumDark, style = UnicumType.Detail
        )
        UnicumButton(tr("Scollega e cancella"), onClick = {
            confirmDelete = false
            scope.launch { deleteError = McpSync.deleteAccount(context) }
        })
        TextButton(onClick = { confirmDelete = false }) { Text(tr("Annulla"), color = UnicumPrimary) }
    }
}

/** Riga del Profilo: stato breve di "La tua AI". */
val yourAiSummary: String
    @Composable get() = if (McpSync.enabled) tr("Attiva: collega Claude o un'altra AI ai tuoi dati") else tr("Spenta: fai leggere i tuoi dati a Claude o a un'altra AI")

/**
 * Collegamento aperto da un link `/collega/<id>` (bottone "Apri UNICUM" o QR): dice quale AI chiede l'accesso e da
 * quanto, e lo conferma con un tocco. Se "La tua AI" è spenta, prima chiede il consenso.
 */
@Composable
fun McpLinkPrompt() {
    val id = McpSync.linkRequest ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember(id) { mutableStateOf<McpLinkInfo?>(null) }
    var state by remember(id) { mutableStateOf("loading") } // loading, ask, expired, error, done, denied
    var problem by remember(id) { mutableStateOf<String?>(null) }
    var propose by remember(id) { mutableStateOf(true) }
    var busy by remember(id) { mutableStateOf(false) }
    var active by remember(id) { mutableStateOf(McpSync.enabled) }

    fun close() {
        val outside = McpSync.linkFromOutside
        McpSync.linkRequest = null
        McpSync.linkFromOutside = false
        McpSync.linkHandoff = false
        // Aperto dalla pagina dell'AI: si torna lì, dove la pagina finisce il collegamento da sola
        if (outside && (state == "done" || state == "denied")) context.activity()?.finish()
    }

    /**
     * Stesso telefono: apre l'indirizzo di ritorno dell'AI. Android lo dà all'app dell'AI (App Link verificato, per
     * Claude `claude.ai/api/mcp/auth_callback`), che finisce il collegamento; dal browser invece il sito dell'AI
     * chiederebbe di accedere di nuovo. Se non si apre niente resta il dialog e la pagina fa da sola.
     */
    fun handBack(back: String?, outcome: String) {
        state = outcome
        if (back == null) return
        val opened = runCatching {
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(back)))
        }.isSuccess
        if (opened) {
            McpSync.linkRequest = null
            McpSync.linkFromOutside = false
            McpSync.linkHandoff = false
            context.activity()?.finish()
        }
    }

    LaunchedEffect(id, active) {
        if (!active) return@LaunchedEffect
        McpSync.linkInfo(context, id)
            .onSuccess { i ->
                info = i
                state = if (i == null) "expired" else "ask"
                propose = i?.scope?.contains("proponi") == true
            }
            .onFailure { problem = it.message; state = "error" }
    }

    UnicumDialog(onDismiss = { close() }, spacing = 12.dp) {
        if (!active) {
            Text(tr("Collega la tua AI"), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                ConsentBlock(tr("Attiva e continua")) { active = true }
            }
            TextButton(onClick = { close() }) { Text(tr("Annulla"), color = UnicumPrimary) }
            return@UnicumDialog
        }
        when (state) {
            "loading" -> Text(tr("Caricamento…"), color = UnicumDark, style = UnicumType.Body)
            "expired" -> {
                Text(tr("Richiesta scaduta"), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
                Text(tr("Il collegamento dura 5 minuti e si usa una volta: ricomincia dall'AI."), color = UnicumDark, style = UnicumType.Detail)
                UnicumButton(tr("Chiudi"), onClick = { close() })
            }
            "error" -> {
                Text(tr("Non riesco a raggiungere il server: %s", problem ?: ""), color = UnicumDark, style = UnicumType.Detail)
                UnicumButton(tr("Chiudi"), onClick = { close() })
            }
            "done", "denied" -> {
                Text(
                    if (state == "done") tr("%s è collegata", info?.client ?: "AI") else tr("Collegamento rifiutato"),
                    color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold
                )
                if (state == "done") Text(
                    tr("Torna a %s: la pagina si chiude da sola. Quello che aggiunge lo trovi qui nell'app.", info?.client ?: "AI"),
                    color = UnicumDark, style = UnicumType.Detail
                )
                UnicumButton(if (McpSync.linkFromOutside) tr("Torna indietro") else tr("Chiudi"), onClick = { close() })
            }
            else -> {
                val i = info ?: return@UnicumDialog
                Text(tr("Collegare %s a UNICUM?", i.client), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
                Text(
                    tr("Chiesto %d secondi fa, si torna a %s.", i.ageSeconds, i.redirectHost),
                    color = UnicumDark.copy(alpha = .75f), style = UnicumType.Detail
                )
                Text(tr("Potrà leggere i dati che UNICUM manda al server."), color = UnicumDark, style = UnicumType.Body)
                if (i.scope.contains("proponi")) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Può aggiungere e modificare dati"), color = UnicumDark, style = UnicumType.Detail, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = propose, onCheckedChange = { propose = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = UnicumOnPrimary, checkedTrackColor = UnicumPrimary,
                            uncheckedTrackColor = UnicumAccent.copy(alpha = .3f)
                        )
                    )
                }
                Text(
                    tr("Conferma solo se il collegamento l'hai appena avviato tu. Non usare link o QR ricevuti da altri."),
                    color = UnicumDark.copy(alpha = .75f), style = UnicumType.Caption
                )
                problem?.let { Text(it, color = DeleteRed, style = UnicumType.Caption) }
                UnicumButton(tr("Consenti"), enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        McpSync.decideLink(context, id, approve = true, propose = propose)
                            .onSuccess { d -> if (d.ok) handBack(d.back, "done") else state = "expired" }
                            .onFailure { problem = it.message }
                        busy = false
                    }
                })
                TextButton(enabled = !busy, onClick = {
                    scope.launch {
                        val d = McpSync.decideLink(context, id, approve = false, propose = false).getOrNull()
                        handBack(d?.back, "denied")
                    }
                }) { Text(tr("Rifiuta"), color = UnicumPrimary) }
            }
        }
    }
}
