package io.github.peol13.unicum.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.peol13.unicum.data.AccountStore
import io.github.peol13.unicum.data.UnicaConsent
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.ui.screens.ProjectLinks
import io.github.peol13.unicum.ui.screens.openUrl
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumType
import kotlinx.coroutines.launch

/**
 * La finestra del consenso a Unica: va in una sola posizione dell'app (MainActivity) e compare quando qualcosa chiama
 * [UnicaConsent.require]. Il testo dice le stesse cose dell'informativa (sezione «Assistente Unica»): cosa parte, per dove,
 * che il server non lo salva, che si può ritirare. Se si cambia, aggiornare anche l'informativa e `UnicaConsent.VERSION`.
 */
@Composable
fun UnicaConsentHost() {
    if (!UnicaConsent.asking) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    UnicumDialog(onDismiss = { if (!busy) UnicaConsent.decline() }) {
        Text(tr("Prima di usare Unica"), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
        Text(
            tr("Unica è un'intelligenza artificiale. Per risponderti l'app invia al server di UNICUM il tuo messaggio, un riepilogo del profilo e solo i dati che servono alla domanda (pasti, allenamenti, sonno…) oppure la foto del piatto. Il server li inoltra a un fornitore di AI (Groq, Cloudflare o Google), anche fuori dall'Unione Europea."),
            color = UnicumDark, style = UnicumType.Detail
        )
        Text(
            tr("Sono dati relativi alla salute: li inviamo solo con il tuo consenso. Il server di UNICUM non li salva. Puoi ritirare il consenso quando vuoi da Profilo → Account."),
            color = UnicumDark, style = UnicumType.Detail
        )
        Text(
            tr("Unica può sbagliare: non fa diagnosi e non dà consigli medici."),
            color = UnicumDark, style = UnicumType.Detail
        )
        TextButton(onClick = { openUrl(context, ProjectLinks.PRIVACY) }) {
            Text(tr("Leggi l'informativa sulla privacy"), color = UnicumPrimary)
        }
        problem?.let { Text(it, color = UnicumDark, style = UnicumType.Detail) }
        Spacer(Modifier.height(2.dp))
        UnicumButton(
            if (busy) tr("Un attimo…") else tr("Accetto"),
            onClick = {
                busy = true
                problem = null
                scope.launch {
                    try {
                        UnicaConsent.accept(context)
                    } catch (e: AccountStore.AccountException) {
                        problem = e.message
                    } catch (e: Exception) {
                        problem = tr("Nessuna connessione al server: controlla la rete e riprova")
                    }
                    busy = false
                }
            },
            enabled = !busy
        )
        TextButton(onClick = { UnicaConsent.decline() }, enabled = !busy) { Text(tr("Non ora"), color = UnicumPrimary) }
    }
}
