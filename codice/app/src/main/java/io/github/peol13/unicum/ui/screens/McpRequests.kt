package io.github.peol13.unicum.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import io.github.peol13.unicum.UnicumAppState
import io.github.peol13.unicum.data.McpSync
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.ui.components.UnicumButton
import io.github.peol13.unicum.ui.components.UnicumCard
import io.github.peol13.unicum.ui.components.UnicumDialog
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumType
import kotlinx.coroutines.launch

/**
 * Le richieste dell'AI che aspettano conferma ([McpSync.needsConfirmation]: quelle che tolgono qualcosa), una per volta
 * con "Accetta" o "Scarta"; le altre si applicano da sole. Qui si dice anche se una di quelle non è andata.
 * "Più tardi" chiude la finestra fino alla prossima apertura.
 */
@Composable
fun McpRequestsOnHome() {
    if (!McpSync.enabled) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var later by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val waiting = McpSync.pending.filter { McpSync.needsConfirmation(it) }
    val w = waiting.firstOrNull()
    val shownProblem = problem ?: McpSync.applyProblem
    if (later || (w == null && shownProblem == null)) return
    val clearProblem = { problem = null; McpSync.applyProblem = null }

    UnicumDialog(onDismiss = { later = true }, spacing = 12.dp) {
        Text(tr("Richiesta dalla tua AI"), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
        shownProblem?.let {
            Text(tr("Non applicata: %s", it), color = UnicumDark.copy(alpha = .85f), style = UnicumType.Detail)
        }
        if (w != null) {
            UnicumCard {
                // Tutta la richiesta, anche se lunga (scorre): niente si accetta senza poterlo leggere
                Column(
                    Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(McpSync.describe(w), color = UnicumDark, style = UnicumType.Detail)
                }
            }
            if (waiting.size > 1) {
                Text(tr("Altre in attesa: %d", waiting.size - 1), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail)
            }
            UnicumButton(tr("Accetta"), enabled = !busy, onClick = {
                busy = true
                clearProblem()
                scope.launch {
                    problem = McpSync.apply(context, w)
                    UnicumAppState.reloadFromDatabase(context)
                    busy = false
                    scope.launch { McpSync.sync(context, force = true) }
                }
            })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(enabled = !busy, onClick = {
                    McpSync.reject(context, w)
                    clearProblem()
                }) { Text(tr("Scarta"), color = UnicumPrimary) }
                TextButton(onClick = { later = true }) { Text(tr("Più tardi"), color = UnicumPrimary) }
            }
        } else {
            UnicumButton(tr("Fatto"), onClick = { clearProblem() })
        }
    }
}
