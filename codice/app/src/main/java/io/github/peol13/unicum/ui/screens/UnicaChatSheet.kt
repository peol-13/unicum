package io.github.peol13.unicum.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.peol13.unicum.data.AccountStore
import io.github.peol13.unicum.data.UnicaChat
import io.github.peol13.unicum.data.UnicaLogic
import io.github.peol13.unicum.data.UnicaConsent
import io.github.peol13.unicum.data.UnicaQuota
import io.github.peol13.unicum.data.UnicaStore
import io.github.peol13.unicum.data.UnicaTools
import io.github.peol13.unicum.data.UnicaUndo
import io.github.peol13.unicum.i18n.I18n
import io.github.peol13.unicum.i18n.tk
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.ui.components.DeleteRed
import io.github.peol13.unicum.ui.components.KeepSheetStill
import io.github.peol13.unicum.ui.components.TallSheetInsets
import io.github.peol13.unicum.ui.components.UnicaMark
import io.github.peol13.unicum.ui.components.UnicaQuotaBadge
import io.github.peol13.unicum.ui.components.SignInContent
import io.github.peol13.unicum.ui.components.SignInReason
import io.github.peol13.unicum.ui.components.UnicumButton
import io.github.peol13.unicum.ui.components.UnicumDialog
import io.github.peol13.unicum.ui.components.unicumFieldColors
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumBackground
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumOnPrimary
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumSurface
import io.github.peol13.unicum.ui.theme.UnicumType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * Chi apre la chat con Unica da qualunque schermata: il segno al centro della barra in basso ([fresh] = sempre una chat
 * nuova) o la pillola della Home (riprende quella usata negli ultimi 10 minuti). La chat la mostra [UnicaChatHost].
 */
object UnicaChatLauncher {
    var isOpen by mutableStateOf(false)
        private set
    var fresh by mutableStateOf(false)
        private set

    fun open(fresh: Boolean) { this.fresh = fresh; isOpen = true }
    fun close() { isOpen = false }
}

/**
 * La chat aperta da [UnicaChatLauncher], sopra qualunque schermata (sta in MainActivity). Senza Unica (1.4) al suo posto
 * c'è "Unica sta arrivando", con l'accesso e [onOpenBackup] per attivare il backup sul cloud.
 */
@Composable
fun UnicaChatHost(onOpenBackup: () -> Unit) {
    if (!UnicaChatLauncher.isOpen) return
    if (UnicaQuota.visible) UnicaChatSheet(fresh = UnicaChatLauncher.fresh, onDismiss = UnicaChatLauncher::close)
    else io.github.peol13.unicum.ui.components.SignInSheet(
        io.github.peol13.unicum.ui.components.SignInReason.SOON,
        onDismiss = UnicaChatLauncher::close,
        onSignedIn = { UnicaChatLauncher.close(); onOpenBackup() }
    )
}

/**
 * La chat con Unica, a tutta altezza. Si apre dalla pillola della Home e dal segno al centro della barra in basso e non manda foto (le foto dei piatti
 * passano dalla ricerca degli alimenti o da "Aggiungi pasto con AI"). In alto il contatore dei messaggi di oggi
 * ([UnicaQuota], assente per chi non ha limiti) e la cronologia: le chat restano solo sul telefono ([UnicaStore]).
 * Il modello gira sul server, gli strumenti sul telefono ([UnicaChat], [UnicaTools]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnicaChatSheet(onDismiss: () -> Unit, fresh: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun close() { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } }

    var signedIn by remember { mutableStateOf(AccountStore.signedIn) }
    // Si riprende l'ultima chat solo se è stata usata da poco (10 minuti); se no, o dalla barra in basso, una nuova
    var openId by remember {
        mutableStateOf(
            if (fresh) "" else UnicaStore.list(context).firstOrNull { System.currentTimeMillis() - it.updatedAt < RESUME_MS }?.id ?: ""
        )
    }
    // Cambia a ogni "nuova chat": anche da una chat nuova ancora vuota si riparte da capo
    var newCount by remember { mutableStateOf(0) }
    var showList by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = UnicumBackground,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = UnicumAccent) },
        contentWindowInsets = { TallSheetInsets }
    ) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(0.96f).imePadding()) {
            when {
                // Senza account la pillola apre la schermata di accesso; appena entrati, la chat
                !signedIn -> SignInContent(SignInReason.AI, onClose = ::close, onSignedIn = { signedIn = true })
                showList -> ChatList(
                    onBack = { showList = false },
                    onOpen = { openId = it; showList = false }
                )
                else -> androidx.compose.runtime.key(openId, newCount) {
                    ChatView(
                        key = openId,
                        onClose = ::close,
                        onHistory = { showList = true },
                        onNew = { openId = ""; newCount++ }
                    )
                }
            }
        }
    }
}

/** Una chat usata entro questo tempo si riprende riaprendo Unica; più vecchia, si parte da una nuova. */
private const val RESUME_MS = 10 * 60 * 1000L

/** Barra in alto: chiudi (freccia giù), segno e nome, contatore dei messaggi, nuova chat e cronologia. */
@Composable
private fun ChatTopBar(onClose: () -> Unit, onHistory: () -> Unit, onNew: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        CircleIcon(Icons.Rounded.KeyboardArrowDown, tr("Chiudi"), onClose)
        Spacer(Modifier.width(10.dp))
        UnicaMark(26.dp)
        Spacer(Modifier.width(8.dp))
        Text("Unica", color = UnicumDark, style = UnicumType.Section, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        UnicaQuotaBadge(UnicaQuota.Kind.MESSAGE)
        Spacer(Modifier.width(8.dp))
        CircleIcon(Icons.Rounded.Add, tr("Nuova chat"), onNew)
        Spacer(Modifier.width(8.dp))
        CircleIcon(Icons.Rounded.History, tr("Le tue chat"), onHistory)
    }
}

@Composable
private fun CircleIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(CircleShape).background(UnicumSurface).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) { Icon(icon, description, tint = UnicumDark, modifier = Modifier.size(24.dp)) }
}

/** Data breve della cronologia: l'ora se è di oggi, "ieri", poi giorno e mese (con l'anno se non è quest'anno). */
private fun shortWhen(millis: Long): String {
    val zone = java.time.ZoneId.systemDefault()
    val at = java.time.Instant.ofEpochMilli(millis).atZone(zone)
    val today = java.time.LocalDate.now(zone)
    val day = at.toLocalDate()
    return when {
        day == today -> DateFormat.getTimeInstance(DateFormat.SHORT, I18n.locale).format(Date(millis))
        day == today.minusDays(1) -> tr("Ieri")
        day.year == today.year -> java.time.format.DateTimeFormatter.ofPattern(
            android.text.format.DateFormat.getBestDateTimePattern(I18n.locale, "dMMM"), I18n.locale
        ).format(at)
        else -> DateFormat.getDateInstance(DateFormat.SHORT, I18n.locale).format(Date(millis))
    }
}

/** Cronologia: le chat salvate sul telefono, la più recente in cima. */
@Composable
private fun ChatList(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    var chats by remember { mutableStateOf(UnicaStore.list(context)) }
    var toDelete by remember { mutableStateOf<UnicaStore.Chat?>(null) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircleIcon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Indietro"), onBack)
            Spacer(Modifier.width(12.dp))
            Text(tr("Le tue chat"), color = UnicumDark, style = UnicumType.Section, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        if (chats.isEmpty()) Text(
            tr("Nessuna chat salvata. Le conversazioni restano solo su questo telefono."),
            color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail
        )
        // Elenco compatto: un riquadro solo, una riga per chat (titolo e ora, sotto l'ultima risposta), cestino a destra
        LazyColumn(
            Modifier.weight(1f).nestedScroll(KeepSheetStill),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 12.dp)
        ) {
            itemsIndexed(chats, key = { _, c -> c.id }) { i, c ->
                val first = i == 0
                val last = i == chats.lastIndex
                val shape = RoundedCornerShape(
                    topStart = if (first) 18.dp else 0.dp, topEnd = if (first) 18.dp else 0.dp,
                    bottomStart = if (last) 18.dp else 0.dp, bottomEnd = if (last) 18.dp else 0.dp
                )
                Column(Modifier.fillMaxWidth().clip(shape).background(UnicumSurface)) {
                    if (!first) Box(Modifier.padding(start = 14.dp).fillMaxWidth().height(1.dp).background(UnicumDark.copy(alpha = .07f)))
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(c.id) }.padding(start = 14.dp, top = 9.dp, bottom = 9.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    c.title.ifBlank { tr("Nuova chat") }, color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium,
                                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(shortWhen(c.updatedAt), color = UnicumDark.copy(alpha = .45f), style = UnicumType.Caption, maxLines = 1)
                            }
                            val reply = UnicaLogic.rich(c.lines.lastOrNull { it.kind == "unica" }?.text.orEmpty()).text.replace('\n', ' ').take(120)
                            if (reply.isNotEmpty()) Text(
                                reply, color = UnicumDark.copy(alpha = .58f), style = UnicumType.Caption, maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).clickable { toDelete = c },
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.DeleteOutline, tr("Elimina"), tint = UnicumDark.copy(alpha = .4f), modifier = Modifier.size(19.dp)) }
                    }
                }
            }
        }
    }
    toDelete?.let { c ->
        UnicumDialog(onDismiss = { toDelete = null }) {
            Text(tr("Eliminare la chat?"), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
            Text(tr("«%s» sparisce dal telefono. Non si può annullare.", c.title), color = UnicumDark.copy(alpha = .7f), style = UnicumType.Body)
            UnicumButton(tr("Elimina"), onClick = {
                UnicaStore.delete(context, c.id)
                chats = UnicaStore.list(context)
                toDelete = null
            })
            TextButton(onClick = { toDelete = null }, modifier = Modifier.fillMaxWidth()) { Text(tr("Annulla"), color = UnicumDark.copy(alpha = .7f)) }
        }
    }
}

/** Domande di esempio a chat vuota (un tocco = si manda). */
private val SUGGESTIONS = listOf(
    tk("Come ho dormito questa settimana?"),
    tk("Quante proteine ho mangiato oggi?"),
    tk("Com'è andato il mio ultimo allenamento?"),
    tk("A colazione ho mangiato 40 g di avena e uno yogurt")
)

/** Chi ha risposto (dalla riga del costo), solo per chi la sta provando. */
private fun handledBy(cost: String?): String? {
    val first = cost?.substringBefore(" · ")?.takeUnless { it.contains("neuroni") || it.isBlank() } ?: return null
    return first.split(" + ").joinToString(" + ") {
        when (it) {
            "telefono" -> "telefono (senza AI)"
            "mistral" -> "Mistral (Cloudflare)"
            "gpt-oss-120b" -> "gpt-oss 120B (Groq)"
            "gpt-oss-20b" -> "gpt-oss 20B (Groq)"
            else -> it
        }
    }
}

@Composable
private fun ChatView(key: String, onClose: () -> Unit, onHistory: () -> Unit, onNew: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chat = remember(key) { (if (key.isEmpty()) null else UnicaStore.load(context, key)) ?: UnicaStore.newChat() }
    val lines = remember(key) { mutableStateListOf<UnicaStore.Line>().also { it.addAll(chat.lines) } }
    var input by remember(key) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Pair<String, CompletableDeferred<Boolean>>?>(null) }
    val listState = rememberLazyListState()
    val canWrite = UnicaQuota.canUse(context, UnicaQuota.Kind.MESSAGE)
    val tester = UnicaQuota.unlimited

    // Ogni nuova riga (o "sta scrivendo") porta in fondo
    LaunchedEffect(lines.size, busy) {
        val count = lines.size + (if (busy) 1 else 0)
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    val confirm = remember {
        UnicaTools.Confirm { text ->
            withContext(Dispatchers.Main) {
                val d = CompletableDeferred<Boolean>()
                pending = text to d
                d.await()
            }
        }
    }

    fun persist() {
        chat.lines.clear(); chat.lines.addAll(lines)
        UnicaStore.save(context, chat)
    }

    fun send(textIn: String = input) {
        val text = textIn.trim()
        if (busy || text.isEmpty() || !UnicaQuota.canUse(context, UnicaQuota.Kind.MESSAGE)) return
        // Senza il consenso esplicito non parte niente: si chiede, e dopo "Accetto" il messaggio parte da solo
        if (!UnicaConsent.granted(context)) { UnicaConsent.require(context) { send(text) }; return }
        lines += UnicaStore.Line("user", text)
        chat.history += UnicaChat.Msg("user", text)
        input = ""
        error = null
        busy = true
        persist()
        scope.launch {
            try {
                val r = UnicaChat.turn(context, chat.history, null, confirm) { out, callId ->
                    lines += UnicaStore.Line("note", out.step.orEmpty(), undo = out.undo, callId = callId)
                    persist()
                }
                // Conta ogni messaggio a cui Unica ha risposto, anche se ha risposto il telefono
                UnicaQuota.spend(context, UnicaQuota.Kind.MESSAGE)
                UnicaStore.addNeurons(context, r.neurons)
                lines += UnicaStore.Line(
                    "unica", r.text.ifBlank { tr("Non ho una risposta: prova a chiedermelo in un altro modo.") }, pending = r.pending,
                    cost = String.format(I18n.locale, "%s · %.1f neuroni · %d token in, %d out · %.1f s", r.model, r.neurons, r.promptTokens, r.completionTokens, r.ms / 1000.0)
                )
            } catch (e: AccountStore.AccountException) {
                error = e.message
            } catch (e: Exception) {
                error = tr("Unica non risponde: controlla la connessione e riprova.")
            }
            busy = false
            persist()
        }
    }

    fun register(index: Int) {
        val line = lines.getOrNull(index) ?: return
        val meal = line.pending?.let { UnicaLogic.parseMeal(it) } ?: return
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                val out = withContext(Dispatchers.Default) { UnicaTools.meal(context, meal, write = true) }
                lines[index] = UnicaStore.Line(line.kind, line.text, line.photo, line.cost)
                val id = "pasto" + System.currentTimeMillis()
                chat.history += UnicaChat.Msg("assistant", out.reply, toolCallId = id)
                if (out.step != null) lines += UnicaStore.Line("note", out.step, undo = out.undo, callId = id) else error = out.reply
                persist()
            } catch (e: Exception) {
                error = e.message ?: tr("Non sono riuscita a registrarlo: riprova.")
            }
            busy = false
        }
    }

    fun undo(index: Int) {
        val line = lines.getOrNull(index) ?: return
        val data = line.undo ?: return
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                val problem = withContext(Dispatchers.Default) { UnicaUndo.run(context, data) }
                if (problem != null) error = problem else {
                    lines[index] = UnicaStore.Line("note", line.text, callId = line.callId, undone = true)
                    val i = chat.history.indexOfLast { it.toolCallId == line.callId }
                    if (i >= 0) chat.history[i] = chat.history[i].let { UnicaChat.Msg(it.role, it.text + " (poi ANNULLATO dall'utente)", it.toolCalls, it.toolCallId) }
                    persist()
                }
            } catch (e: Exception) {
                error = e.message ?: tr("Non sono riuscita ad annullarlo: riprova.")
            }
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        ChatTopBar(onClose = onClose, onHistory = onHistory, onNew = onNew)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (lines.isEmpty() && !busy) EmptyChat()
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().nestedScroll(KeepSheetStill),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)
            ) {
                itemsIndexed(lines) { index, m ->
                    when (m.kind) {
                        "user" -> UserBubble(m)
                        "note" -> ActionNote(m, enabled = !busy, onUndo = { undo(index) })
                        else -> UnicaBubble(m, tester, enabled = !busy, onRegister = { register(index) })
                    }
                }
                if (busy) item { Typing() }
            }
        }
        error?.let { Text(it, color = DeleteRed, style = UnicumType.Detail, modifier = Modifier.padding(vertical = 4.dp)) }
        if (lines.isEmpty() && canWrite) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SUGGESTIONS.forEach { s ->
                    val label = tr(s)
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).border(1.dp, UnicumAccent, RoundedCornerShape(50)).background(UnicumSurface)
                            .clickable(enabled = !busy) { send(label) }.padding(horizontal = 16.dp, vertical = 10.dp)
                    ) { Text(label, color = UnicumDark, style = UnicumType.Detail, maxLines = 1) }
                }
            }
        }
        if (canWrite) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input, onValueChange = { input = it.take(1000) },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(tr("Chiedi a Unica…")) },
                    shape = RoundedCornerShape(26.dp), colors = unicumFieldColors(), maxLines = 5
                )
                Spacer(Modifier.width(10.dp))
                val ready = input.isNotBlank() && !busy
                Box(
                    Modifier.size(52.dp).clip(CircleShape).background(if (ready) UnicumPrimary else UnicumPrimary.copy(alpha = .35f))
                        .clickable(enabled = ready) { send() },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.ArrowUpward, tr("Invia"), tint = UnicumOnPrimary) }
            }
        } else {
            Column(
                Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(20.dp)).background(UnicumSurface).padding(16.dp)
            ) {
                Text(tr("Per oggi è tutto"), color = UnicumDark, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold)
                Text(
                    tr("Hai usato i %d messaggi di oggi: Unica torna domani. Le chat restano qui, puoi rileggerle quando vuoi.", UnicaQuota.Kind.MESSAGE.limit),
                    color = UnicumDark.copy(alpha = .7f), style = UnicumType.Detail
                )
            }
        }
        Text(
            tr("Unica risponde con i tuoi dati di UNICUM. Non è un parere medico."),
            color = UnicumDark.copy(alpha = .5f), style = UnicumType.Caption, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp)
        )
    }

    pending?.let { (text, answer) ->
        UnicumDialog(onDismiss = { answer.complete(false); pending = null }) {
            Text(tr("Confermi?"), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
            Text(text, color = UnicumDark.copy(alpha = .75f), style = UnicumType.Body)
            UnicumButton(tr("Sì, procedi"), onClick = { answer.complete(true); pending = null })
            TextButton(onClick = { answer.complete(false); pending = null }, modifier = Modifier.fillMaxWidth()) {
                Text(tr("No, lascia stare"), color = UnicumDark.copy(alpha = .7f))
            }
        }
    }
}

/** Chat vuota: il segno grande e cosa può fare. */
@Composable
private fun EmptyChat() {
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        UnicaMark(72.dp)
        Spacer(Modifier.height(14.dp))
        Text(tr("Ciao, sono Unica"), color = UnicumDark, style = UnicumType.Section, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            tr("Chiedimi di sonno, pasti, allenamenti e recupero, oppure dimmi cosa hai mangiato e lo registro io."),
            color = UnicumDark.copy(alpha = .65f), style = UnicumType.Body, textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun UserBubble(m: UnicaStore.Line) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier.widthIn(max = 300.dp)
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 22.dp, bottomEnd = 6.dp))
                .background(UnicumPrimary).padding(horizontal = 18.dp, vertical = 12.dp)
        ) {
            // Le chat di prova vecchie possono avere una foto
            m.photo?.let { name -> ChatPhoto(name) }
            if (m.text.isNotBlank()) Text(m.text, color = UnicumOnPrimary, style = UnicumType.Emphasis)
        }
    }
}

@Composable
private fun ChatPhoto(name: String) {
    val context = LocalContext.current
    val bmp = remember(name) { UnicaStore.photoBytes(context, name)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
    if (bmp != null) {
        Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().heightIn(max = 170.dp).clip(RoundedCornerShape(14.dp)))
        Spacer(Modifier.height(6.dp))
    }
}

/** La risposta con il grassetto disegnato (SemiBold: il Bold non fa parte del font dell'app). */
private fun richText(raw: String): AnnotatedString {
    val r = UnicaLogic.rich(raw)
    return AnnotatedString(r.text, r.bold.map { AnnotatedString.Range(SpanStyle(fontWeight = FontWeight.SemiBold), it.first, it.last + 1) })
}

@Composable
private fun UnicaBubble(m: UnicaStore.Line, tester: Boolean, enabled: Boolean, onRegister: () -> Unit) {
    Column(
        Modifier.fillMaxWidth(0.9f)
            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 6.dp))
            .background(UnicumSurface)
            .border(1.dp, UnicumAccent.copy(alpha = .5f), RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 6.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Text(richText(m.text), color = UnicumDark, style = UnicumType.Emphasis)
        if (m.pending != null) {
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(UnicumAccent.copy(alpha = .35f))
                    .clickable(enabled = enabled) { onRegister() }.padding(horizontal = 16.dp, vertical = 9.dp)
            ) { Text(tr("Registra nel diario"), color = UnicumPrimary, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold) }
        }
        // Solo in prova: chi ha risposto e quanto è costato
        if (tester) m.cost?.let { cost ->
            Spacer(Modifier.height(8.dp))
            val first = cost.substringBefore(" · ")
            val who = handledBy(cost) ?: first
            Text(if (first == "telefono") who else who + cost.removePrefix(first), color = UnicumDark.copy(alpha = .45f), style = UnicumType.Note)
        }
    }
}

/** Quello che Unica ha fatto nell'app (pasto scritto, seduta spostata…), con "Annulla". */
@Composable
private fun ActionNote(m: UnicaStore.Line, enabled: Boolean, onUndo: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(0.9f).clip(RoundedCornerShape(18.dp)).background(UnicumAccent.copy(alpha = .22f))
            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
            .alpha(if (m.undone) .55f else 1f),
        verticalAlignment = Alignment.Top
    ) {
        Icon(Icons.Rounded.CheckCircle, null, tint = UnicumPrimary, modifier = Modifier.size(20.dp).padding(top = 2.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(m.text, color = UnicumDark, style = UnicumType.Detail)
            if (m.undone) Text(tr("Annullato"), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption, fontWeight = FontWeight.SemiBold)
        }
        if (!m.undone && m.undo != null) TextButton(onClick = onUndo, enabled = enabled) {
            Text(tr("Annulla"), color = UnicumPrimary, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** "Sta scrivendo": tre puntini che pulsano. */
@Composable
private fun Typing() {
    val t = rememberInfiniteTransition(label = "typing")
    Row(
        Modifier.clip(RoundedCornerShape(22.dp)).background(UnicumSurface).padding(horizontal = 18.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        repeat(3) { i ->
            val a by t.animateFloat(.25f, 1f, infiniteRepeatable(tween(500, delayMillis = i * 160), RepeatMode.Reverse), label = "dot$i")
            Box(Modifier.size(8.dp).alpha(a).clip(CircleShape).background(UnicumPrimary))
        }
    }
}
