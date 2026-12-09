package io.github.peol13.unicum.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.peol13.unicum.data.AccountStore
import io.github.peol13.unicum.data.UnicaQuota
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumBackground
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumSurface
import io.github.peol13.unicum.ui.theme.UnicumType
import kotlinx.coroutines.launch

/** Per cosa si chiede l'accesso: cambia solo la frase sotto il titolo. */
enum class SignInReason { AI, BACKUP, SOON }

/**
 * La schermata "Accedi o registrati" (8/12/2026, richiesta dell'utente): compare quando chi non ha l'account tocca
 * una funzione che lo richiede (Unica, foto del piatto con l'AI, backup sul cloud). Le funzioni restano a vista anche
 * senza account, così vien voglia di iscriversi: qui si spiega cosa si ottiene e si entra con Google (l'account si crea
 * da solo se manca). Dopo l'accesso [onSignedIn] riprende quello che si voleva fare. A foglio intero; per una
 * schermata che è già un foglio (la chat) c'è [SignInContent].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignInSheet(reason: SignInReason, onDismiss: () -> Unit, onSignedIn: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun close(then: () -> Unit) { scope.launch { sheetState.hide() }.invokeOnCompletion { then() } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = UnicumBackground,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = UnicumAccent) },
        contentWindowInsets = { TallSheetInsets }
    ) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(0.96f)) {
            SignInContent(reason, onClose = { close(onDismiss) }, onSignedIn = { close(onSignedIn) })
        }
    }
}

/** Il contenuto della schermata di accesso, da mettere in un foglio già aperto (riempie lo spazio che ha). */
@Composable
fun SignInContent(reason: SignInReason, onClose: () -> Unit, onSignedIn: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val soon = reason == SignInReason.SOON
    // "Unica sta arrivando" si vede anche con l'account: niente da accedere, resta il collegamento al backup
    val ready = soon && AccountStore.signedIn

    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(
                Modifier.size(42.dp).clip(CircleShape).background(UnicumSurface).clickable { onClose() },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Close, tr("Chiudi"), tint = UnicumDark, modifier = Modifier.size(22.dp)) }
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            UnicaMark(76.dp)
            Spacer(Modifier.height(18.dp))
            Text(if (soon) tr("Unica sta arrivando") else tr("Accedi o registrati"), color = UnicumDark, style = UnicumType.Page, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                when (reason) {
                    SignInReason.AI -> tr("Per parlare con Unica e riconoscere i piatti dalle foto serve un account.")
                    SignInReason.BACKUP -> tr("Per salvare i tuoi dati sul cloud serve un account: è lì che vanno le copie.")
                    SignInReason.SOON ->
                        if (ready) tr("Hai già l'account: quando Unica arriva sei pronto. Intanto puoi attivare il backup sul cloud.")
                        else tr("Intanto registrati o accedi: attivi il backup sul cloud e ti prepari per accedere a Unica.")
                },
                color = UnicumDark.copy(alpha = .7f), style = UnicumType.Body, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(UnicumSurface).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // Unica si mostra solo a chi può già usarla (oggi solo nelle build di prova).
                if (UnicaQuota.visible) {
                    Benefit(
                        icon = { UnicaMark(26.dp) },
                        title = tr("Unica, la tua AI"),
                        text = tr("Chiedile di sonno, pasti e allenamenti: risponde con i tuoi dati e registra quello che le scrivi.")
                    )
                    Benefit(
                        icon = { Icon(AiPhotoIcon, null, tint = UnicumPrimary, modifier = Modifier.size(22.dp)) },
                        title = tr("Pasti da una foto"),
                        text = tr("Fotografi il piatto e Unica riconosce gli alimenti e stima i grammi.")
                    )
                }
                Benefit(
                    icon = { Icon(Icons.Rounded.CloudDone, null, tint = UnicumPrimary, modifier = Modifier.size(22.dp)) },
                    title = tr("Backup sul cloud"),
                    text = tr("I tuoi dati si salvano da soli, cifrati, e restano allineati su tutti i tuoi dispositivi.")
                )
                if (soon) Benefit(
                    icon = { UnicaMark(26.dp) },
                    title = tr("Pronto per Unica"),
                    text = tr("Unica sarà la tua AI dentro UNICUM: per usarla servirà questo account.")
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        problem?.let { Text(it, color = DeleteRed, style = UnicumType.Detail, modifier = Modifier.padding(bottom = 8.dp)) }
        UnicumButton(
            if (ready) tr("Attiva il backup sul cloud") else if (busy) tr("Controllo…") else tr("Continua con Google"),
            enabled = !busy,
            onClick = {
                if (ready) {
                    onSignedIn()
                    return@UnicumButton
                }
                busy = true
                problem = null
                scope.launch {
                    try {
                        AccountStore.signInWithGoogle(context)
                        if (AccountStore.signedIn) onSignedIn()
                    } catch (e: AccountStore.AccountException) {
                        problem = e.message
                    } catch (e: Exception) {
                        problem = tr("Accesso con Google non riuscito: riprova")
                    }
                    busy = false
                }
            }
        )
        Spacer(Modifier.height(10.dp))
        if (!ready) Text(
            tr("Se non hai ancora un account si crea da solo. Di Google usiamo solo la tua email. Il resto di UNICUM funziona anche senza account."),
            color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
        )
        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            Text(if (ready) tr("Chiudi") else tr("Non ora"), color = UnicumDark.copy(alpha = .7f))
        }
    }
}

@Composable
private fun Benefit(icon: @Composable () -> Unit, title: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(UnicumAccent.copy(alpha = .3f)), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = UnicumDark, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold)
            Text(text, color = UnicumDark.copy(alpha = .65f), style = UnicumType.Detail)
        }
    }
}
