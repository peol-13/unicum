package io.github.peol13.unicum.ui.screens

import io.github.peol13.unicum.i18n.I18n

import io.github.peol13.unicum.i18n.trp

import io.github.peol13.unicum.i18n.tr

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.peol13.unicum.UnicumAppState
import io.github.peol13.unicum.data.AccountStore
import io.github.peol13.unicum.data.CloudBackup
import io.github.peol13.unicum.data.AutoBackupPolicy
import io.github.peol13.unicum.data.BackupCodec
import io.github.peol13.unicum.data.BackupFile
import io.github.peol13.unicum.data.NotionPlan
import io.github.peol13.unicum.data.UnicumRepository
import io.github.peol13.unicum.ui.components.CardHeader
import io.github.peol13.unicum.ui.components.UnicumButton
import io.github.peol13.unicum.ui.components.UnicumCard
import io.github.peol13.unicum.ui.components.UnicumDialog
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumOnPrimary
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.peol13.unicum.ui.theme.UnicumType

private class PendingImport(val file: BackupFile, val plan: BackupCodec.Plan)

/** Esporta/importa i dati creati nell'app, per non perderli cambiando telefono. */
@Composable
fun BackupPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<PendingImport?>(null) }
    // Spento ogni volta che si apre la pagina: il token entra nel file solo per scelta esplicita
    var withNotion by remember { mutableStateOf(false) }
    // Già fatto in MainActivity; ripetuto per sicurezza (non fa niente se già inizializzato)
    NotionPlan.init(context)

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        val includeNotion = withNotion && NotionPlan.connected
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    io.github.peol13.unicum.data.AnonCount.action("backup")
                    val text = UnicumRepository.exportBackup(context, includeNotion)
                    // "wt" svuota il file prima di scrivere; alcuni posti (app di cloud) non lo conoscono: il file è nuovo, "w" basta
                    val out = runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
                        ?: context.contentResolver.openOutputStream(uri, "w") ?: error("file non apribile")
                    out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                }.isSuccess
            }
            busy = false
            message = when {
                !ok -> tr("Non sono riuscito a salvare il file.")
                includeNotion -> tr("Backup salvato, con il token di Notion: non condividere il file e tienilo in un posto sicuro.")
                else -> tr("Backup salvato. Conservalo in un posto sicuro (Drive, PC).")
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)!!.use { String(it.readBytes(), Charsets.UTF_8) }
                    BackupCodec.decode(text)
                }.getOrNull()
            }
            if (result == null) {
                message = tr("Il file non è un backup di UNICUM leggibile.")
            } else {
                pending = PendingImport(result, UnicumRepository.planImport(context, result))
            }
            busy = false
        }
    }

    CloudBackupCard(onMessage = { message = it }, onRestore = { file ->
        scope.launch { pending = PendingImport(file, UnicumRepository.planImport(context, file)) }
    })
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
        TextButton(
            enabled = !busy,
            onClick = { runCatching { exportLauncher.launch(BackupCodec.nameFor(UnicumRepository.today())) }.onFailure { message = NO_FILE_PICKER } }
        ) { Text(tr("Esporta manualmente"), color = UnicumPrimary, style = UnicumType.Caption) }
        TextButton(
            enabled = !busy,
            onClick = { runCatching { importLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/*")) }.onFailure { message = NO_FILE_PICKER } }
        ) { Text(tr("Importa manualmente"), color = UnicumPrimary, style = UnicumType.Caption) }
    }
    if (NotionPlan.connected) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                tr("Includi il collegamento a Notion nell'esportazione (token in chiaro nel file)"),
                color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption, lineHeight = 15.sp, modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(10.dp))
            Switch(
                checked = withNotion, onCheckedChange = { withNotion = it },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = UnicumOnPrimary, checkedTrackColor = UnicumPrimary,
                    uncheckedTrackColor = UnicumAccent.copy(alpha = .3f)
                )
            )
        }
    }
    message?.let {
        Spacer(Modifier.height(12.dp))
        Text(it, color = UnicumDark.copy(alpha = .8f), style = UnicumType.Detail, lineHeight = 18.sp)
    }

    pending?.let { p ->
        ImportConfirmDialog(
            p,
            onCancel = { pending = null },
            onConfirm = {
                pending = null
                busy = true
                scope.launch {
                    val waiting = runCatching {
                        UnicumRepository.applyImport(context, p.file, p.plan)
                        UnicumAppState.afterImport(context)
                        UnicumRepository.pendingBackupRuns(context)
                    }.getOrNull()
                    busy = false
                    message = when {
                        waiting == null -> tr("Importazione non riuscita.")
                        waiting > 0 -> trp(waiting, "Importazione completata. Sensazioni e scarpe di %d corsa si assegnano dopo la sincronizzazione con Health Connect.", "Importazione completata. Sensazioni e scarpe di %d corse si assegnano dopo la sincronizzazione con Health Connect.")
                            
                        else -> tr("Importazione completata.")
                    }
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}

/** Backup sul cloud: ce l'ha chiunque abbia un account; più dispositivi con lo stesso account si tengono allineati. */
@Composable
private fun CloudBackupCard(onMessage: (String) -> Unit, onRestore: (BackupFile) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    androidx.compose.runtime.LaunchedEffect(Unit) { CloudBackup.init(context); AccountStore.init(context) }
    var busy by remember { mutableStateOf(false) }
    val signedIn = AccountStore.signedIn
    // Senza account il backup resta a vista: il tasto apre la schermata di accesso, poi la card mostra lo stato
    var signingIn by remember { mutableStateOf(false) }
    if (signingIn) io.github.peol13.unicum.ui.components.SignInSheet(
        io.github.peol13.unicum.ui.components.SignInReason.BACKUP,
        onDismiss = { signingIn = false },
        onSignedIn = { signingIn = false }
    )
    val state = CloudBackup.state
    val health = CloudBackup.health()

    fun runNow(overrideHold: Boolean) {
        busy = true
        scope.launch {
            val r = CloudBackup.run(context, force = true, overrideHold = overrideHold)
            busy = false
            onMessage(when (r) {
                is CloudBackup.Outcome.Saved -> tr("Fatto: letto e salvato sul cloud (%s).", formatSize(r.bytes))
                CloudBackup.Outcome.UpToDate -> tr("Fatto: sei allineato al cloud.")
                is CloudBackup.Outcome.Held -> r.message
                is CloudBackup.Outcome.Failed -> r.message
                CloudBackup.Outcome.NotConfigured -> tr("Accedi per usare il backup sul cloud")
                CloudBackup.Outcome.NotDue -> ""
            })
        }
    }

    UnicumCard {
        CardHeader(Icons.Rounded.Save, tr("Backup sul cloud"))
        Spacer(Modifier.height(6.dp))
        val gray = UnicumDark.copy(alpha = .6f)
        if (!signedIn) {
            Text(
                tr("Con un account UNICUM i tuoi dati si salvano da soli sul cloud, cifrati, e si allineano tra i tuoi dispositivi."),
                color = gray, style = UnicumType.Caption, lineHeight = 17.sp
            )
            Spacer(Modifier.height(12.dp))
            UnicumButton(tr("Attiva il backup sul cloud"), onClick = { signingIn = true })
        } else {
            fun whenText(ms: Long) = if (ms > 0) SimpleDateFormat(tr("d MMM, HH:mm"), I18n.locale).format(Date(ms)) else tr("ancora nessuna")
            Text(
                tr("Automatico: legge e scrive sul cloud (%s) ogni mezz'ora circa, così i dispositivi con questo account restano allineati. Il token di Notion non viene mai caricato.", AccountStore.email ?: ""),
                color = gray, style = UnicumType.Caption, lineHeight = 17.sp
            )
            Spacer(Modifier.height(8.dp))
            Text(
                tr("Ultima scrittura: %s", whenText(state.lastSuccessMillis) + if (state.lastBytes > 0 && state.lastSuccessMillis > 0) " · " + formatSize(state.lastBytes) else ""),
                color = UnicumDark.copy(alpha = .8f), style = UnicumType.Detail
            )
            Text(tr("Ultima lettura: %s", whenText(state.lastReadMillis)), color = UnicumDark.copy(alpha = .8f), style = UnicumType.Detail)
            val problem = state.held ?: state.lastError
            if (problem != null && health != AutoBackupPolicy.Health.OK) {
                Text(problem, color = UnicumDark, style = UnicumType.Caption, lineHeight = 17.sp, modifier = Modifier.padding(top = 6.dp))
            } else if (health == AutoBackupPolicy.Health.STALE) {
                Text(
                    tr("Non c'è un backup riuscito da qualche giorno: apri l'app con la rete accesa o riprova ora."),
                    color = UnicumDark, style = UnicumType.Caption, lineHeight = 17.sp, modifier = Modifier.padding(top = 6.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            if (state.held != null) {
                UnicumButton(tr("Salva comunque"), enabled = !busy, onClick = { runNow(overrideHold = true) })
                Spacer(Modifier.height(8.dp))
            }
            UnicumButton(if (busy) tr("Sincronizzo...") else tr("Backup sul cloud"), enabled = !busy, onClick = { runNow(overrideHold = false) })
            TextButton(
                enabled = !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        val file = runCatching { CloudBackup.fetch(context) }
                        busy = false
                        file.onSuccess(onRestore).onFailure { onMessage(it.message ?: tr("Ripristino non riuscito.")) }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(tr("Ripristina tutto dal cloud (anche impostazioni e programmi)"), color = UnicumPrimary, style = UnicumType.Caption) }
        }
    }
}

private fun formatSize(bytes: Long): String =
    if (bytes >= 1_000_000) String.format(I18n.locale, "%.1f MB", bytes / 1_000_000.0) else "${maxOf(1L, bytes / 1000)} kB"

@Composable
private fun ImportConfirmDialog(p: PendingImport, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val plan = p.plan
    UnicumDialog(onCancel, spacing = 10.dp) {
        Text(tr("Importare il backup?"), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
        if (plan.isEmpty) {
            Text(
                tr("Tutto quello che c'è nel file è già nell'app: non c'è niente da aggiungere."),
                color = UnicumDark.copy(alpha = .75f), style = UnicumType.Body, lineHeight = 20.sp
            )
        } else {
            Text(
                tr("Verranno aggiunti: %s", listOfNotNull(
                    plan.newMeals.size.takeIf { it > 0 }?.let { trp(it, "%d alimento nei pasti", "%d alimenti nei pasti") },
                    plan.newActivities.size.takeIf { it > 0 }?.let { trp(it, "%d allenamento", "%d allenamenti") },
                    plan.newFoods.size.takeIf { it > 0 }?.let { trp(it, "%d prodotto salvato", "%d prodotti salvati") },
                    plan.newDrinks.size.takeIf { it > 0 }?.let { trp(it, "%d bevanda", "%d bevande") },
                    plan.newRunFeedback.takeIf { it > 0 }?.let { trp(it, "le sensazioni di %d allenamento", "le sensazioni di %d allenamenti") },
                    plan.newRoutes.takeIf { it > 0 }?.let { trp(it, "il percorso di %d allenamento", "i percorsi di %d allenamenti") }
                ).ifEmpty { listOf(tr("solo le impostazioni")) }.joinToString(", ")) +
                    (if (plan.days > 0) ", " + trp(plan.days, "su %d giorno", "su %d giorni") + "." else "."),
                color = UnicumDark, style = UnicumType.Body, lineHeight = 20.sp
            )
            val skipped = plan.skippedMeals + plan.skippedActivities
            if (skipped > 0) {
                Text(
                    tr("%d voci erano già presenti e non vengono ripetute.", skipped),
                    color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail
                )
            }
            if (plan.hasSettings) {
                Text(
                    tr("Il profilo, gli obiettivi e le preferenze del file sostituiranno quelli attuali; gli alimenti personali si uniscono."),
                        
                    color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail, lineHeight = 18.sp
                )
            }
            if (plan.hasGoals) {
                Text(
                    tr("Gli obiettivi di corsa del file sostituiranno quelli attuali."),
                    color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail, lineHeight = 18.sp
                )
            }
            if (plan.hasPlan) {
                Text(
                    tr("Il programma di allenamento del file sostituirà quello tenuto nell'app."),
                    color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail, lineHeight = 18.sp
                )
            }
            if (plan.hasCycle) {
                Text(
                    tr("I giorni del ciclo e le sue impostazioni del file sostituiranno quelli attuali."),
                    color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail, lineHeight = 18.sp
                )
            }
            if (plan.hasNotion) {
                Text(
                    tr("Il file contiene il collegamento a Notion: l'app si ricollega senza reinserire il token."),
                    color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail, lineHeight = 18.sp
                )
            }
            if (plan.hasReminders) {
                Text(
                    tr("Anche gli orari dei promemoria vengono dal file. Su un telefono nuovo apri poi Profilo → Notifiche per consentire le notifiche."),
                        
                    color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail, lineHeight = 18.sp
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        if (!plan.isEmpty) UnicumButton(tr("Importa"), onClick = onConfirm)
        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
            Text(if (plan.isEmpty) tr("Chiudi") else tr("Annulla"), color = UnicumPrimary)
        }
    }
}

/** Il selettore dei file di Android manca (telefoni senza l'app File o con i documenti disattivati). */
private val NO_FILE_PICKER: String get() = tr("Su questo telefono non c'è un'app per scegliere dove salvare o aprire i file.")
