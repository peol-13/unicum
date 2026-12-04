package io.github.peol13.unicum.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
 * Le richieste di scrittura dell'AI in attesa ([McpSync.pending]): una per volta, con "Accetta" o "Scarta".
 * Niente si scrive nei dati dell'app senza questa conferma. "Più tardi" chiude la finestra fino alla prossima apertura.
 */
@Composable
fun McpRequestsOnHome() {
    if (!McpSync.enabled) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var later by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val w = McpSync.pending.firstOrNull()
    if (later || (w == null && problem == null)) return

    UnicumDialog(onDismiss = { later = true }, spacing = 12.dp) {
        Text(tr("Richiesta dalla tua AI"), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
        problem?.let {
            Text(tr("Non applicata: %s", it), color = UnicumDark.copy(alpha = .85f), style = UnicumType.Detail)
        }
        if (w != null) {
            UnicumCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(McpSync.describe(w), color = UnicumDark, style = UnicumType.Detail)
                }
            }
            if (McpSync.pending.size > 1) {
                Text(tr("Altre in attesa: %d", McpSync.pending.size - 1), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail)
            }
            UnicumButton(tr("Accetta"), enabled = !busy, onClick = {
                busy = true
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
                    problem = null
                }) { Text(tr("Scarta"), color = UnicumPrimary) }
                TextButton(onClick = { later = true }) { Text(tr("Più tardi"), color = UnicumPrimary) }
            }
        } else {
            UnicumButton(tr("Fatto"), onClick = { problem = null })
        }
    }
}
