package io.github.peol13.unicum.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import io.github.peol13.unicum.UnicumAppState
import io.github.peol13.unicum.data.BodyMeasurement
import io.github.peol13.unicum.data.DateUtils
import io.github.peol13.unicum.data.HealthConnectWriter
import io.github.peol13.unicum.data.MealTime
import io.github.peol13.unicum.data.UnicumRepository
import io.github.peol13.unicum.data.Units
import io.github.peol13.unicum.i18n.lfmt
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.ui.components.MealTimePill
import io.github.peol13.unicum.ui.components.UnicumButton
import io.github.peol13.unicum.ui.components.UnicumCard
import io.github.peol13.unicum.ui.components.UnicumDatePickerDialog
import io.github.peol13.unicum.ui.components.UnicumDialog
import io.github.peol13.unicum.ui.components.rememberHaptics
import io.github.peol13.unicum.ui.components.unicumFieldColors
import io.github.peol13.unicum.ui.components.unicumFieldTextStyle
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumType
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Nuova misura del corpo scritta a mano (dal + della pagina "Peso e composizione"): peso obbligatorio, massa grassa
 * e grasso corporeo facoltativi. Si salva nell'app e in Health Connect; se manca il permesso di scrittura lo si
 * chiede al primo salvataggio (la misura resta comunque nell'app).
 */
@Composable
fun BodyMeasurementDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    var dateIso by rememberSaveable { mutableStateOf(DateUtils.today().toString()) }
    var minute by rememberSaveable { mutableStateOf(MealTime.now()) }
    var weight by rememberSaveable { mutableStateOf("") }
    var fatMass by rememberSaveable { mutableStateOf("") }
    var fatPct by rememberSaveable { mutableStateOf("") }
    var pickingDate by remember { mutableStateOf(false) }
    val date = DateUtils.parse(dateIso)
    val unit = Units.weightUnit()
    val check = BodyMeasurement.check(weight, fatMass, fatPct)

    fun save() {
        val kg = check.weightKg ?: return
        UnicumAppState.addBodyMeasurement(context, dateIso, minute, kg, check.fatPct)
        onDismiss()
    }

    // Senza permesso di scrittura lo si chiede una volta qui; qualunque risposta, la misura si salva
    val permissionLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        save()
    }

    if (pickingDate) {
        UnicumDatePickerDialog(
            initial = date, onDismiss = { pickingDate = false },
            onPick = { dateIso = it.toString() }, max = DateUtils.today()
        )
    }

    UnicumDialog(onDismiss, spacing = 12.dp) {
        Text(tr("Nuova misurazione"), color = UnicumDark, style = UnicumType.Section, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Quando"), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            DatePill(date) { pickingDate = true }
            MealTimePill(minute, { minute = it }, title = tr("Orario della misura"))
        }
        BodyField(
            weight, { weight = BodyMeasurement.cleanInput(it) }, tr("Peso"), unit,
            error = when (check.problem) {
                BodyMeasurement.Problem.WEIGHT_RANGE -> tr("Controlla il peso: sembra fuori misura.")
                else -> null
            }
        )
        BodyField(
            fatMass, { fatMass = BodyMeasurement.cleanInput(it) }, tr("Massa grassa (facoltativa)"), unit,
            error = when (check.problem) {
                BodyMeasurement.Problem.MASS_RANGE -> tr("La massa grassa sembra fuori misura rispetto al peso.")
                else -> null
            },
            hint = if (fatPct.isBlank() && check.ok && check.fatPct != null)
                tr("Grasso corporeo: %s%%", lfmt("%.1f", check.fatPct)) else null
        )
        BodyField(
            fatPct, { fatPct = BodyMeasurement.cleanInput(it, 1) }, tr("Grasso corporeo (facoltativo)"), "%",
            error = when (check.problem) {
                BodyMeasurement.Problem.PCT_RANGE -> tr("Scrivi una percentuale tra 2 e 70.")
                BodyMeasurement.Problem.MISMATCH -> tr("Massa grassa e percentuale non tornano con il peso: lasciane una sola.")
                else -> null
            },
            hint = if (fatMass.isBlank() && check.ok && check.fatPct != null && check.weightKg != null)
                tr("Massa grassa: %s", Units.weight(check.weightKg * check.fatPct / 100)) else null
        )
        Text(
            tr("Va anche in Health Connect, così la leggono le altre app."),
            color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption
        )
        UnicumButton(tr("Salva"), enabled = check.ok, onClick = {
            haptics.confirm()
            scope.launch {
                val missing = HealthConnectWriter.missingBodyPermissions(context)
                if (!missing.isNullOrEmpty()) runCatching { permissionLauncher.launch(missing) }.onFailure { save() }
                else save()
            }
        })
        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text(tr("Annulla"), color = UnicumDark.copy(alpha = .7f))
        }
    }
}

@Composable
private fun BodyField(value: String, onChange: (String) -> Unit, label: String, unit: String, error: String?, hint: String? = null) {
    OutlinedTextField(
        textStyle = unicumFieldTextStyle(),
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        suffix = { Text(unit) },
        isError = error != null,
        supportingText = (error ?: hint)?.let { { Text(it) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        shape = RoundedCornerShape(14.dp),
        colors = unicumFieldColors(),
        modifier = Modifier.fillMaxWidth()
    )
}

/** Pillola con il giorno della misura ("Oggi", "Ieri" o la data): toccandola si apre il calendario. */
@Composable
private fun DatePill(date: LocalDate, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(UnicumAccent.copy(alpha = .28f))
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 14.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.CalendarMonth, tr("Giorno"), tint = UnicumPrimary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(DateUtils.relativeLabel(date), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Misure scritte a mano nell'app (una al giorno, come nel grafico), dalla più recente, con la X per cancellarle
 * (anche da Health Connect; "Annulla" le rimette). Non compare se non ce ne sono.
 */
@Composable
fun ManualMeasurementsCard() {
    val context = LocalContext.current.applicationContext
    val list by produceState(emptyList<UnicumRepository.ManualBody>(), UnicumAppState.health) {
        value = UnicumRepository.loadManualBody(context)
    }
    if (list.isEmpty()) return
    var showAll by remember { mutableStateOf(false) }
    val shown = if (showAll) list else list.take(5)
    UnicumCard {
        Text(tr("Misure scritte a mano"), color = UnicumDark, style = UnicumType.Card, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        shown.forEach { m ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        m.weightKg?.let { Units.weight(it) } ?: "–",
                        color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium
                    )
                    Text(
                        listOfNotNull(
                            DateUtils.relativeLabel(DateUtils.parse(m.date)),
                            m.fatPct?.let { tr("grasso %s%%", lfmt("%.1f", it)) },
                            if (m.fatPct != null && m.weightKg != null) Units.weight(m.weightKg * m.fatPct / 100) else null
                        ).joinToString(" · "),
                        color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption
                    )
                }
                Icon(
                    Icons.Rounded.Close, tr("Elimina"), tint = UnicumDark.copy(alpha = .45f),
                    modifier = Modifier.size(36.dp).clip(RoundedCornerShape(50))
                        .clickable { UnicumAppState.removeBodyMeasurement(context, m.date) }.padding(8.dp)
                )
            }
        }
        if (list.size > shown.size) {
            TextButton(onClick = { showAll = true }) {
                Text(tr("Mostra tutte (%d)", list.size), color = UnicumPrimary)
            }
        }
    }
}
