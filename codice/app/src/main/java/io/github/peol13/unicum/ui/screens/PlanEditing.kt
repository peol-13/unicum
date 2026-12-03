package io.github.peol13.unicum.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.peol13.unicum.data.DateUtils
import io.github.peol13.unicum.data.LocalPlan
import io.github.peol13.unicum.data.PlanEdits
import io.github.peol13.unicum.data.PlanMatch
import io.github.peol13.unicum.data.PlanPdfParser
import io.github.peol13.unicum.data.PlannedRun
import io.github.peol13.unicum.data.Sport
import io.github.peol13.unicum.data.TrainingPlan
import io.github.peol13.unicum.data.UnicumRepository
import io.github.peol13.unicum.data.WorkoutAnalysis
import io.github.peol13.unicum.data.WorkoutDetail
import io.github.peol13.unicum.data.WorkoutFeedback
import io.github.peol13.unicum.data.runKindLabel
import io.github.peol13.unicum.i18n.I18n
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.ui.Route
import io.github.peol13.unicum.ui.components.SheetLabel
import io.github.peol13.unicum.ui.components.UnicumButton
import io.github.peol13.unicum.ui.components.UnicumChip
import io.github.peol13.unicum.ui.components.UnicumDatePickerDialog
import io.github.peol13.unicum.ui.components.UnicumSheet
import io.github.peol13.unicum.ui.components.rememberHaptics
import io.github.peol13.unicum.ui.components.unicumFieldColors
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumOnPrimary
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumSecondary
import io.github.peol13.unicum.ui.theme.UnicumSurface
import io.github.peol13.unicum.ui.theme.UnicumType
import kotlinx.coroutines.launch
import java.time.LocalDate

/** "Notion", "PDF" o "programma": da dove viene la seduta, per "Torna alla versione di …" e "Notion: 10". */
internal fun planOriginName(): String = when {
    TrainingPlan.source == TrainingPlan.Source.NOTION -> "Notion"
    LocalPlan.data.sourceName != null -> tr("PDF")
    else -> tr("programma")
}

/** "dal programma di Notion" / "dal PDF «…»" / "scritta nell'app". */
private fun planSourceText(): String = when {
    TrainingPlan.source == TrainingPlan.Source.NOTION -> tr("dal programma di Notion")
    LocalPlan.data.sourceName != null -> tr("dal PDF «%s»", LocalPlan.data.sourceName!!)
    else -> tr("scritta nell'app")
}

/**
 * Il dettaglio di una seduta del programma (tocco su una riga): numeri, struttura o esercizi e le azioni "Segna come
 * fatta", "Modifica", "Saltata"; per una seduta già chiusa "Segna da fare" e, se c'è, l'allenamento abbinato.
 */
@Composable
internal fun SessionSheet(
    r: PlannedRun,
    workout: WorkoutDetail?,
    onDismiss: () -> Unit,
    onMarkDone: () -> Unit,
    onEdit: () -> Unit,
    onExercises: () -> Unit,
    onNavigate: (Route) -> Unit
) {
    val strength = r.sportKind.isStrength
    val skipped = r.status == LocalPlan.STATUS_SKIPPED
    val done = workout != null || r.status == LocalPlan.STATUS_DONE
    val haptics = rememberHaptics()
    UnicumSheet(onDismiss = onDismiss) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    listOfNotNull(r.localDate?.let { DateUtils.shortLabel(it) }, planSourceText()).joinToString(" · "),
                    color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption
                )
                Text(r.name, color = UnicumDark, style = UnicumType.Section, fontWeight = FontWeight.SemiBold)
            }
            when {
                r.kind != null -> KindPill(runKindLabel(r.kind))
                strength -> KindPill(r.sportKind.label)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            if (strength) BigStat(r.exercises.size.takeIf { it > 0 }?.toString() ?: "–", tr("Esercizi"), Modifier.weight(1f))
            else BigStat(r.km?.let { "${PlanPdfParser.shortKm(it)} km" } ?: "–", tr("Obiettivo"), Modifier.weight(1f))
            BigStat(r.minutes?.let { "$it′" } ?: "–", tr("Durata"), Modifier.weight(1f))
            BigStat(r.rpe?.let { "$it/10" } ?: "–", "RPE", Modifier.weight(1f))
        }
        r.pace?.let { Text(tr("Ritmo: %s", it), color = UnicumDark.copy(alpha = .75f), style = UnicumType.Detail) }
        val exercises = r.exercises
        if (exercises.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(UnicumSurface).padding(16.dp)) { ExerciseList(exercises) }
        } else r.structure?.let {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(UnicumSurface)
                .border(1.dp, UnicumAccent.copy(alpha = .35f), RoundedCornerShape(18.dp)).padding(16.dp)) {
                Text(it, color = UnicumDark, style = UnicumType.Body, lineHeight = 20.sp)
            }
        }
        if (PlanEdits.of(r.id)?.changesContent == true) EditedBadge()
        when {
            workout != null -> {
                SheetAction(Icons.Rounded.CheckCircle, tr("Fatta: %s", doneText(workout)), primary = false) {
                    onDismiss(); onNavigate(Route.Workout(workout.externalId))
                }
            }
            done -> Text(
                if (r.workoutId == PlanMatch.NO_WATCH) tr("Fatta senza orologio%s", r.doneOn?.let { " · " + DateUtils.shortLabel(DateUtils.parse(it)) } ?: "")
                else tr("Segnata come fatta"),
                color = UnicumPrimary, style = UnicumType.Detail, fontWeight = FontWeight.Medium
            )
            skipped -> Text(tr("Saltata"), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.height(2.dp))
        if (!done && !skipped) {
            SheetAction(Icons.Rounded.CheckCircle, tr("Segna come fatta"), primary = true) { onMarkDone() }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SheetAction(Icons.Rounded.Edit, tr("Modifica"), Modifier.weight(1f)) { onEdit() }
                SheetAction(Icons.Rounded.Block, tr("Saltata"), Modifier.weight(1f)) {
                    haptics.confirm(); PlanEdits.markSkipped(r.id); onDismiss()
                }
            }
        } else {
            if (done && workout == null && strength) SheetAction(Icons.Rounded.Edit, tr("Esercizi fatti")) { onExercises() }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SheetAction(Icons.Rounded.Edit, tr("Modifica"), Modifier.weight(1f)) { onEdit() }
                // Una seduta abbinata per giorno (non segnata nell'app) non si "riapre": l'allenamento c'è
                if (r.status == LocalPlan.STATUS_DONE || skipped) {
                    SheetAction(Icons.Rounded.Replay, tr("Segna da fare"), Modifier.weight(1f)) {
                        haptics.tick(); PlanEdits.reopen(r.id); onDismiss()
                    }
                }
            }
        }
    }
}

private fun doneText(w: WorkoutDetail): String =
    if (Sport.ofWorkout(w.type)?.isStrength == true) strengthSummary(w)
    else listOfNotNull(w.distanceM?.let { "${WorkoutAnalysis.formatKm(it)} km" }, WorkoutAnalysis.formatDuration(w.movingSeconds)).joinToString(" in ")

/** Pulsante del foglio: pieno (azione principale) o tenue. */
@Composable
private fun SheetAction(icon: ImageVector, text: String, modifier: Modifier = Modifier, primary: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(50))
            .background(if (primary) UnicumPrimary else UnicumAccent.copy(alpha = .30f))
            .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = if (primary) UnicumOnPrimary else UnicumPrimary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = if (primary) UnicumOnPrimary else UnicumPrimary, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Il segno "modificata nell'app". */
@Composable
internal fun EditedBadge() = Badge(Icons.Rounded.Edit, tr("modificata nell'app"), UnicumSecondary)

/** Il segno "senza orologio". */
@Composable
internal fun NoWatchBadge() = Badge(Icons.Rounded.Block, tr("senza orologio"), androidx.compose.ui.graphics.Color(0xFFC79A5B))

@Composable
internal fun Badge(icon: ImageVector, text: String, color: androidx.compose.ui.graphics.Color) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = .18f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = UnicumDark.copy(alpha = .75f), modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(5.dp))
        Text(text, color = UnicumDark.copy(alpha = .8f), style = UnicumType.Caption, fontWeight = FontWeight.Medium)
    }
}

/**
 * "Segna come fatta": il giorno (anche anticipata o spostata), l'allenamento registrato quel giorno dello stesso sport da
 * collegare oppure "Fatta senza orologio" (conta nelle statistiche con i valori del programma), RPE e nota.
 * [workouts] = allenamenti registrati (tutti gli sport seguiti).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MarkDoneSheet(r: PlannedRun, workouts: List<WorkoutDetail>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val today = DateUtils.today()
    val planned = r.localDate
    var day by remember { mutableStateOf(planned?.takeIf { !it.isAfter(today) } ?: today) }
    var picking by remember { mutableStateOf(false) }
    // Allenamenti di quel giorno e dello stesso sport: si propone di collegarne uno
    val sameDay = workouts.filter { it.date == day.toString() && (Sport.ofWorkout(it.type) ?: Sport.RUN).family == r.family }
        .sortedByDescending { it.movingSeconds }
    var chosen by remember(day) { mutableStateOf(sameDay.firstOrNull()?.externalId ?: PlanMatch.NO_WATCH) }
    var rpe by remember { mutableStateOf<Int?>(null) }
    var note by remember { mutableStateOf("") }

    if (picking) UnicumDatePickerDialog(day, onDismiss = { picking = false }, onPick = { day = it }, max = today.plusDays(7))

    UnicumSheet(
        onDismiss = onDismiss, title = tr("Segna come fatta"),
        subtitle = listOfNotNull(r.name, planned?.let { tr("prevista %s", DateUtils.shortLabel(it).lowercase(I18n.locale)) }).joinToString(" · ")
    ) {
        SheetLabel(tr("Quando l'hai fatta?"))
        val days = ((3L downTo 0L).map { today.minusDays(it) } + listOfNotNull(planned)).distinct().sorted()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            days.forEach { d ->
                val label = DateUtils.shortLabel(d).substringBeforeLast(' ') + when (d) {
                    today -> " · " + tr("oggi")
                    planned -> " · " + tr("prevista")
                    else -> ""
                }
                UnicumChip(label, day == d, { day = d })
            }
            UnicumChip(if (day !in days) DateUtils.shortLabel(day) else tr("Altro giorno"), day !in days, { picking = true })
        }

        SheetLabel(tr("Allenamento registrato"))
        sameDay.forEach { w ->
            ChoiceCard(
                selected = chosen == w.externalId,
                title = tr("%s delle %s", tr(w.type), java.time.Instant.ofEpochMilli(w.startMillis).atZone(java.time.ZoneId.systemDefault()).toLocalTime().let { "%02d:%02d".format(java.util.Locale.ROOT, it.hour, it.minute) }),
                text = doneText(w)
            ) { chosen = w.externalId }
        }
        if (sameDay.isEmpty()) {
            ChoiceCard(
                selected = false, enabled = false,
                title = tr("Nessun allenamento registrato %s", DateUtils.relativeLabel(day).lowercase(I18n.locale)),
                text = tr("Se arriva più tardi da Health Connect, lo colleghi qui")
            ) {}
        }
        val values = listOfNotNull(r.km?.let { "${PlanPdfParser.shortKm(it)} km" }, r.minutes?.let { "$it′" }).joinToString(" e ")
        ChoiceCard(
            selected = chosen == PlanMatch.NO_WATCH,
            title = tr("Fatta senza orologio"),
            text = if (values.isNotEmpty()) tr("Nelle statistiche contano %s del programma. Battito e ritmo non ci sono.", values)
            else tr("Conta tra le sedute fatte. Battito e ritmo non ci sono.")
        ) { chosen = PlanMatch.NO_WATCH }

        SheetLabel(tr("Com'è andata? (RPE)"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (1..10).forEach { v ->
                val on = rpe == v
                Box(
                    Modifier.weight(1f).aspectRatio(1f).clip(CircleShape)
                        .background(if (on) UnicumPrimary else UnicumSurface)
                        .border(1.dp, if (on) UnicumPrimary else UnicumAccent.copy(alpha = .6f), CircleShape)
                        .clickable { haptics.tick(); rpe = if (on) null else v },
                    contentAlignment = Alignment.Center
                ) { Text("$v", color = if (on) UnicumOnPrimary else UnicumDark, style = UnicumType.Caption) }
            }
        }
        OutlinedTextField(
            value = note, onValueChange = { note = it.take(500) },
            placeholder = { Text(tr("Nota (facoltativa)")) },
            colors = unicumFieldColors(), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(), minLines = 2
        )
        UnicumButton(tr("Segna come fatta"), onClick = {
            haptics.confirm()
            PlanEdits.markDone(r.id, day.toString(), chosen)
            // RPE e nota: sulla seduta se senza orologio, altrimenti sull'allenamento collegato
            val key = if (chosen == PlanMatch.NO_WATCH) WorkoutFeedback.planKey(r.id) else chosen
            if (rpe != null || note.isNotBlank()) scope.launch {
                val old = UnicumRepository.loadWorkoutFeedback(context)[key] ?: WorkoutFeedback()
                UnicumRepository.saveWorkoutFeedback(context, key, old.copy(rpe = rpe ?: old.rpe, note = note.trim().ifEmpty { old.note }))
            }
            onDismiss()
        })
    }
}

/** Una scelta con il pallino (radio) dentro una card. */
@Composable
private fun ChoiceCard(selected: Boolean, title: String, text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(UnicumSurface)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) UnicumPrimary else UnicumAccent.copy(alpha = .45f), shape)
            .clickable(enabled = enabled, onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            if (selected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked, null,
            tint = if (selected) UnicumPrimary else UnicumDark.copy(alpha = .4f), modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = UnicumDark.copy(alpha = if (enabled) 1f else .5f), style = UnicumType.Emphasis, fontWeight = FontWeight.Medium)
            Text(text, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Detail, lineHeight = 18.sp)
        }
    }
}

/**
 * "Quale seduta cambi?": le sedute da oggi in poi divise per settimana; per il programma dell'app anche "Aggiungi una
 * seduta". [plan] = programma con le modifiche.
 */
@Composable
internal fun PickSessionSheet(plan: List<PlannedRun>, onDismiss: () -> Unit, onPick: (PlannedRun) -> Unit, onAdd: (() -> Unit)?) {
    val today = DateUtils.today()
    val monday = DateUtils.weekStart(today)
    val upcoming = plan.filter { r -> r.localDate?.let { !it.isBefore(today) } == true && !r.isClosed }.sortedBy { it.date }
    UnicumSheet(
        onDismiss = onDismiss, title = tr("Quale seduta cambi?"),
        subtitle = if (TrainingPlan.source == TrainingPlan.Source.NOTION) tr("Le modifiche restano nell'app, Notion non cambia") else null
    ) {
        if (upcoming.isEmpty()) Text(tr("Nessuna seduta in programma da oggi in poi."), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail)
        upcoming.groupBy { weekGroup(it.localDate!!, monday) }.forEach { (label, list) ->
            SheetLabel(label)
            list.forEach { r ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(UnicumSurface)
                        .border(1.dp, UnicumAccent.copy(alpha = .45f), RoundedCornerShape(20.dp))
                        .clickable { onPick(r) }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SessionMark(r)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.name, color = UnicumDark, style = UnicumType.Emphasis, fontWeight = FontWeight.Medium, maxLines = 1)
                        Text(
                            listOfNotNull(DateUtils.shortLabel(r.localDate!!), r.exercises.size.takeIf { it > 0 }?.let { tr("%d esercizi", it) }).joinToString(" · "),
                            color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption
                        )
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = UnicumDark.copy(alpha = .45f))
                }
            }
        }
        if (onAdd != null) {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onAdd).padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Add, null, tint = UnicumDark.copy(alpha = .55f))
                Spacer(Modifier.width(8.dp))
                Text(tr("Aggiungi una seduta"), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Emphasis)
            }
        }
    }
}

/** "Questa settimana", "Prossima settimana" oppure "Settimana del 14 dic". */
internal fun weekGroup(d: LocalDate, monday: LocalDate): String = when (DateUtils.weekStart(d)) {
    monday -> tr("Questa settimana")
    monday.plusWeeks(1) -> tr("Prossima settimana")
    else -> DateUtils.weekLabel(DateUtils.weekStart(d))
}

/**
 * "Modifica seduta": tipo, giorno, km, minuti e struttura (per la forza gli esercizi stanno nella struttura). Sotto ogni
 * campo cambiato c'è il valore della fonte ("Notion: 10"); **vince sempre l'app**, "Torna alla versione di …" toglie le
 * modifiche. [r] = la seduta com'è ora (con le modifiche).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditSessionSheet(r: PlannedRun, onDismiss: () -> Unit) {
    val original = TrainingPlan.original(r.id) ?: r
    val origin = planOriginName()
    val haptics = rememberHaptics()
    val strength = r.sportKind.isStrength
    var kind by remember { mutableStateOf(r.kind) }
    var date by remember { mutableStateOf(r.localDate ?: DateUtils.today()) }
    var km by remember { mutableStateOf(r.km?.let { PlanPdfParser.shortKm(it) }.orEmpty()) }
    var minutes by remember { mutableStateOf(r.minutes?.toString().orEmpty()) }
    var structure by remember { mutableStateOf(r.structure.orEmpty()) }
    var picking by remember { mutableStateOf(false) }
    if (picking) UnicumDatePickerDialog(date, onDismiss = { picking = false }, onPick = { date = it })

    fun parsedKm() = km.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    fun parsedMin() = minutes.toIntOrNull()?.takeIf { it > 0 }

    UnicumSheet(onDismiss = onDismiss, title = tr("Modifica seduta"), subtitle = original.name) {
        val kinds = (TrainingPlan.kindNamesFor(r.family) + listOfNotNull(original.kind, kind)).distinct()
        if (kinds.isNotEmpty()) {
            SheetLabel(tr("Tipo"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                kinds.forEach { k -> UnicumChip(runKindLabel(k), kind == k, { kind = k }) }
            }
            if (kind != original.kind && original.kind != null) Hint(tr("%s: %s", origin, runKindLabel(original.kind)))
        }

        SheetLabel(tr("Quando"))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(UnicumSurface)
                .border(1.dp, if (date != original.localDate) UnicumSecondary else UnicumAccent.copy(alpha = .6f), RoundedCornerShape(18.dp))
                .clickable { picking = true }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(tr("Giorno"), color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption)
                Text(DateUtils.fullLabel(date), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.Medium)
                if (date != original.localDate && original.localDate != null) Hint(tr("%s: %s", origin, DateUtils.fullLabel(original.localDate!!).lowercase(I18n.locale)))
            }
            Icon(Icons.Rounded.CalendarMonth, null, tint = UnicumPrimary)
        }

        SheetLabel(tr("Quanto"))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!strength) NumberField(tr("Km"), km, { km = it }, KeyboardType.Decimal, Modifier.weight(1f),
                hint = original.km?.takeIf { parsedKm() != it }?.let { tr("%s: %s", origin, PlanPdfParser.shortKm(it)) })
            NumberField(tr("Minuti"), minutes, { minutes = it.filter(Char::isDigit) }, KeyboardType.Number, Modifier.weight(1f),
                hint = original.minutes?.takeIf { parsedMin() != it }?.let { tr("%s: %d", origin, it) })
        }

        SheetLabel(if (strength) tr("Esercizi") else tr("Struttura"))
        OutlinedTextField(
            value = structure, onValueChange = { structure = it.take(1000) },
            placeholder = { Text(if (strength) tr("Panca piana 4×8 60 kg, …") else tr("10′ riscaldamento + 3×(5′ veloce + 2′ lento)…")) },
            supportingText = original.structure?.takeIf { it != structure.trim() && structure.isNotBlank() }?.let { { Text(tr("Cambiata (%s: %s)", origin, it), color = UnicumSecondary, maxLines = 2) } },
            colors = unicumFieldColors(), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth(), minLines = 3
        )

        if (TrainingPlan.source == TrainingPlan.Source.NOTION) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(UnicumAccent.copy(alpha = .30f)).padding(16.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Rounded.Info, null, tint = UnicumPrimary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                    tr("Vince sempre l'app: se cambi questa seduta su Notion, i campi che hai modificato qui restano i tuoi. Gli altri seguono Notion."),
                    color = UnicumDark, style = UnicumType.Detail, lineHeight = 19.sp
                )
            }
        }

        UnicumButton(tr("Salva"), onClick = {
            haptics.confirm()
            val newKm = if (strength) original.km else parsedKm()
            PlanEdits.edit(
                original,
                name = renamed(original, kind, newKm),
                date = date.toString(), kind = kind, km = newKm, minutes = parsedMin(),
                structure = structure.takeIf { it.isNotBlank() }
            )
            onDismiss()
        })
        if (PlanEdits.of(r.id)?.changesContent == true) {
            Row(
                Modifier.fillMaxWidth().clickable { haptics.tick(); PlanEdits.revertContent(r.id); onDismiss() }.padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.AutoMirrored.Rounded.Undo, null, tint = UnicumDark.copy(alpha = .55f), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("Torna alla versione di %s", origin), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Emphasis)
            }
        }
    }
}

/**
 * Il nome della seduta dopo una modifica: "Lungo facile 10 km" con 9 km diventa "Lungo facile 9 km"; se il nome
 * cominciava con il tipo, cambia anche quello. Altrimenti resta com'era.
 */
internal fun renamed(original: PlannedRun, kind: String?, km: Double?): String {
    var name = original.name
    val oldKm = original.km
    if (oldKm != null && km != null && km != oldKm) {
        val old = PlanPdfParser.shortKm(oldKm)
        val re = Regex("(?<![\\d.,])" + Regex.escape(old) + "(?:[.,]0)?\\s*km", RegexOption.IGNORE_CASE)
        name = re.replace(name, "${PlanPdfParser.shortKm(km)} km")
    }
    val oldKind = original.kind
    if (oldKind != null && kind != null && kind != oldKind && name.startsWith(oldKind, ignoreCase = true)) {
        name = kind + name.substring(oldKind.length)
    }
    return name
}

@Composable
private fun Hint(text: String) {
    Text(text, color = UnicumSecondary, style = UnicumType.Caption, fontWeight = FontWeight.Medium)
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit, type: KeyboardType, modifier: Modifier, hint: String?) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        supportingText = hint?.let { { Text(it, color = UnicumSecondary) } },
        colors = unicumFieldColors(), shape = RoundedCornerShape(18.dp), modifier = modifier
    )
}
