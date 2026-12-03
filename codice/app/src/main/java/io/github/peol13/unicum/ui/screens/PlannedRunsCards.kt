package io.github.peol13.unicum.ui.screens

import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.i18n.trp

import io.github.peol13.unicum.ui.Route

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.EditCalendar
import io.github.peol13.unicum.data.PlanEdits
import io.github.peol13.unicum.data.PlanMatch
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumOnPrimary
import io.github.peol13.unicum.ui.theme.UnicumSecondary
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.peol13.unicum.data.DateUtils
import io.github.peol13.unicum.data.LocalPlan
import io.github.peol13.unicum.data.NotionPlan
import io.github.peol13.unicum.data.TrainingPlan
import io.github.peol13.unicum.data.PlannedRun
import io.github.peol13.unicum.data.PlanPdfParser
import io.github.peol13.unicum.data.Sport
import io.github.peol13.unicum.data.WorkoutAnalysis
import io.github.peol13.unicum.data.WorkoutDetail
import io.github.peol13.unicum.data.runKindLabel
import io.github.peol13.unicum.ui.components.CardHeader
import io.github.peol13.unicum.ui.components.ExpandRow
import io.github.peol13.unicum.ui.components.LinkCard
import io.github.peol13.unicum.ui.components.UnicumCard
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumType
import io.github.peol13.unicum.ui.theme.runKindColor
import java.time.LocalDate

/**
 * Le sedute programmate ([TrainingPlan]: Notion, oppure importate da PDF / scritte nell'app, con le modifiche fatte
 * nell'app), di ogni sport, divise per settimana: fatte (con i numeri veri o "senza orologio"), saltate, da fare.
 * Toccando una seduta si apre il dettaglio con "Segna come fatta", "Modifica", "Saltata"; in fondo "Modifica programma".
 * [data] = allenamenti e abbinamento con le sedute ([PlanMatch]); null mentre si carica.
 */
@Composable
internal fun PlannedRunsSection(data: RunList?, onNavigate: (Route) -> Unit) {
    if (TrainingPlan.source == TrainingPlan.Source.NONE) {
        LinkCard(
            Icons.Rounded.CalendarMonth, tr("Aggiungi il programma di allenamento"),
            tr("Da un PDF, scritto a mano o da Notion"),
            onClick = { onNavigate(Route.Notion) }
        )
        return
    }
    val today = DateUtils.today()
    val monday = DateUtils.weekStart(today)
    val plan = data?.plan ?: TrainingPlan.runs
    val matched = data?.matched.orEmpty()
    val workouts = data?.all.orEmpty()
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var doneId by rememberSaveable { mutableStateOf<String?>(null) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var exercisesId by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }

    fun inWeek(r: PlannedRun, start: LocalDate) = r.localDate?.let { !it.isBefore(start) && it.isBefore(start.plusWeeks(1)) } == true
    val thisWeek = plan.filter { inWeek(it, monday) }
    val nextWeek = plan.filter { inWeek(it, monday.plusWeeks(1)) }
    val later = plan.filter { r -> r.localDate?.let { !it.isBefore(monday.plusWeeks(2)) } == true && !r.isClosed }
    val recent = NotionPlan.recent(plan, monday)

    if (thisWeek.isEmpty() && nextWeek.isEmpty() && later.isEmpty()) {
        UnicumCard(onClick = { onNavigate(Route.Notion) }) {
            CardHeader(Icons.Rounded.CalendarMonth, tr("Nessuna seduta in programma"))
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    TrainingPlan.isLocal -> tr("Aggiungi le prossime sedute o importa un nuovo PDF.")
                    NotionPlan.runs.isEmpty() && NotionPlan.lastSyncMillis == 0L -> tr("Il programma non è ancora stato letto.")
                    else -> tr("Aggiungi le prossime sedute nel database del programma su Notion.")
                },
                color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption
            )
        }
    }
    if (thisWeek.isNotEmpty()) {
        GroupLabel(tr("Questa settimana · %d di %d fatte", thisWeek.count { PlanMatch.isDone(it, matched) }, thisWeek.size))
        thisWeek.forEach { r -> SessionRow(r, matched[r.id], today) { openId = r.id }; Spacer(Modifier.height(10.dp)) }
    }
    if (nextWeek.isNotEmpty()) {
        GroupLabel(tr("Prossima settimana"))
        nextWeek.forEach { r -> SessionRow(r, matched[r.id], today) { openId = r.id }; Spacer(Modifier.height(10.dp)) }
    }
    if (later.isNotEmpty()) {
        var open by rememberSaveable { mutableStateOf(false) }
        UnicumCard(padding = 14.dp) {
            Text(trp(later.size, "Più avanti: %d seduta", "Più avanti: %d sedute"), color = UnicumDark, style = UnicumType.Detail, fontWeight = FontWeight.Medium)
            ExpandRow(open, tr("Mostra"), { open = !open })
            if (open) later.forEach { r -> Spacer(Modifier.height(10.dp)); SessionRow(r, null, today) { openId = r.id } }
        }
        Spacer(Modifier.height(10.dp))
    }
    if (recent.isNotEmpty()) {
        RecentPlanCard(recent, matched, onOpen = { openId = it })
        Spacer(Modifier.height(10.dp))
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).border(1.5.dp, UnicumPrimary, RoundedCornerShape(50))
            .clickable { picking = true }.padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.EditCalendar, null, tint = UnicumPrimary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Text(tr("Modifica programma"), color = UnicumPrimary, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold)
    }
    Spacer(Modifier.height(6.dp))
    SyncNote(onNavigate)

    // Finestre: una alla volta
    plan.firstOrNull { it.id == openId }?.let { r ->
        SessionSheet(
            r, matched[r.id], onDismiss = { openId = null },
            onMarkDone = { openId = null; doneId = r.id },
            onEdit = { openId = null; editId = r.id },
            onExercises = { openId = null; exercisesId = r.id },
            onNavigate = onNavigate
        )
    }
    plan.firstOrNull { it.id == doneId }?.let { r -> MarkDoneSheet(r, workouts, onDismiss = { doneId = null }) }
    plan.firstOrNull { it.id == editId }?.let { r -> EditSessionSheet(r, onDismiss = { editId = null }) }
    plan.firstOrNull { it.id == exercisesId }?.let { r -> PlanExercisesDialog(r, onDismiss = { exercisesId = null }) }
    if (picking) PickSessionSheet(
        plan, onDismiss = { picking = false },
        onPick = { picking = false; editId = it.id },
        onAdd = if (TrainingPlan.isLocal) ({ picking = false; adding = true }) else null
    )
    if (adding) PlannedRunDialog(null, onDismiss = { adding = false }, onSave = { LocalPlan.upsert(it); adding = false })
}

@Composable
private fun GroupLabel(text: String) {
    Text(
        text.uppercase(io.github.peol13.unicum.i18n.I18n.locale), color = UnicumDark.copy(alpha = .55f),
        style = UnicumType.Caption, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp, top = 4.dp)
    )
}

/**
 * Una seduta nell'elenco: cerchio (pieno = fatta, barrato = saltata), nome, giorno e cosa si sa ("fatta 6,2 km in 38:10",
 * "Fatta oggi (era gio 3)"), i segni "senza orologio" e "modificata nell'app", il colore del tipo.
 */
@Composable
private fun SessionRow(r: PlannedRun, workout: WorkoutDetail?, today: LocalDate, onClick: () -> Unit) {
    val done = workout != null || r.status == LocalPlan.STATUS_DONE
    val skipped = !done && r.status == LocalPlan.STATUS_SKIPPED
    val noWatch = done && workout == null && r.workoutId == PlanMatch.NO_WATCH
    val original = TrainingPlan.original(r.id)
    val doneDay = workout?.date?.let(LocalDate::parse) ?: r.doneOn?.let(LocalDate::parse)
    val planned = r.localDate
    fun day(d: LocalDate) = if (d == today) tr("oggi, %s", DateUtils.shortLabel(d).lowercase(io.github.peol13.unicum.i18n.I18n.locale)) else DateUtils.shortLabel(d)
    fun short(d: LocalDate) = DateUtils.shortLabel(d).substringBeforeLast(' ').lowercase(io.github.peol13.unicum.i18n.I18n.locale)
    val subtitle = when {
        done && doneDay != null && planned != null && doneDay != planned ->
            tr("Fatta %s (era %s)", day(doneDay), short(planned))
        workout != null -> tr("%s · fatta %s", DateUtils.shortLabel(planned ?: doneDay!!), doneSummary(workout))
        noWatch || done -> tr("%s · fatta", planned?.let(DateUtils::shortLabel) ?: "")
        skipped -> tr("%s · saltata", planned?.let(DateUtils::shortLabel) ?: "")
        else -> listOfNotNull(
            planned?.let { d ->
                val moved = original?.localDate?.takeIf { it != d }
                DateUtils.shortLabel(d) + (moved?.let { " (" + tr("era %s", short(it)) + ")" } ?: "")
            },
            sessionLabel(r)?.takeIf { r.km == null && r.exercises.isEmpty() },
            planSummary(r).takeIf { it != "–" && it != r.kind }
        ).joinToString(" · ")
    }
    val edited = PlanEdits.of(r.id)?.changesContent == true
    UnicumCard(onClick = onClick, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(30.dp).clip(CircleShape)
                    .background(if (done) UnicumPrimary else androidx.compose.ui.graphics.Color.Transparent)
                    .border(2.dp, if (done) UnicumPrimary else UnicumAccent.copy(alpha = .8f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (done) Icon(Icons.Rounded.Check, null, tint = UnicumOnPrimary, modifier = Modifier.size(18.dp))
                else if (skipped) Icon(Icons.Rounded.Block, null, tint = UnicumDark.copy(alpha = .4f), modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    r.name, color = UnicumDark.copy(alpha = if (skipped) .5f else 1f),
                    style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold, maxLines = 1
                )
                Text(subtitle, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption, maxLines = 2)
                if (noWatch || edited) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (noWatch) {
                            NoWatchBadge()
                            planSummary(r).takeIf { it != "–" && it != r.kind }?.let { Badge(Icons.Rounded.Check, it, UnicumSecondary) }
                        }
                        if (edited) EditedBadge()
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            SessionMark(r)
        }
    }
}

/** Il tipo della seduta oppure, per gli sport senza tipo, il nome dello sport. */
private fun sessionLabel(r: PlannedRun): String? = r.kind?.let(::runKindLabel) ?: r.sportKind.takeIf { it.isStrength }?.label

private fun doneSummary(w: WorkoutDetail): String = if (Sport.ofWorkout(w.type)?.isStrength == true) strengthSummary(w) else listOfNotNull(
    w.distanceM?.let { "${WorkoutAnalysis.formatKm(it)} km" },
    WorkoutAnalysis.formatDuration(w.movingSeconds)
).joinToString(" in ")

/** Le sedute delle due settimane prima di questa: fatte (con i numeri reali), saltate o non registrate. */
@Composable
private fun RecentPlanCard(recent: List<PlannedRun>, matched: Map<String, WorkoutDetail>, onOpen: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val done = recent.count { PlanMatch.isDone(it, matched) }
    UnicumCard(padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.History, null, tint = UnicumPrimary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                tr("Settimane prima: %d di %d sedute fatte", done, recent.size),
                color = UnicumDark, style = UnicumType.Detail, fontWeight = FontWeight.Medium
            )
        }
        ExpandRow(open, tr("Piano e allenamenti fatti"), { open = !open })
        if (open) {
            recent.forEach { r ->
                val workout = matched[r.id]
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().clickable { onOpen(r.id) }, verticalAlignment = Alignment.CenterVertically) {
                    SessionMark(r)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${DateUtils.shortLabel(r.localDate!!)} · ${r.name}",
                            color = UnicumDark, style = UnicumType.Detail, fontWeight = FontWeight.Medium, maxLines = 1
                        )
                        Text(
                            when {
                                workout != null -> tr("Piano %s → fatta %s", planSummary(r), doneSummary(workout))
                                r.status == LocalPlan.STATUS_SKIPPED -> tr("Saltata")
                                r.workoutId == PlanMatch.NO_WATCH -> tr("Fatta senza orologio")
                                r.status == LocalPlan.STATUS_DONE -> if (TrainingPlan.isLocal) tr("Segnata come fatta (allenamento non registrato)")
                                    else tr("Completata in Notion, allenamento non trovato nell'app")
                                else -> tr("Nessun allenamento registrato")
                            },
                            color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption, lineHeight = 16.sp
                        )
                    }
                }
            }
        }
    }
}

internal fun planSummary(r: PlannedRun): String {
    val exercises = r.exercises.size.takeIf { it > 0 }?.let { trp(it, "%d esercizio", "%d esercizi") }
    return listOfNotNull(r.km?.let { "${PlanPdfParser.shortKm(it)} km" }, exercises, r.minutes?.let { "$it′" })
        .joinToString(" · ").ifEmpty { r.kind ?: "–" }
}

@Composable
private fun SyncNote(onNavigate: (Route) -> Unit) {
    val text = when {
        TrainingPlan.isLocal -> (LocalPlan.data.sourceName?.let { tr("Dal PDF «%s»", it) } ?: tr("Programma scritto nell'app")) + " · " + tr("tocca per modificarlo")
        NotionPlan.syncing -> tr("Lettura da Notion…")
        NotionPlan.error != null -> NotionPlan.error!!
        NotionPlan.lastSyncMillis > 0 -> tr("Da Notion · letto %s", syncTime(NotionPlan.lastSyncMillis))
        else -> tr("Da Notion")
    }
    Text(
        text,
        color = UnicumDark.copy(alpha = .5f), style = UnicumType.Note,
        modifier = Modifier.clickable { onNavigate(Route.Notion) }.padding(vertical = 4.dp)
    )
}

internal fun syncTime(millis: Long): String {
    val t = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault())
    val day = DateUtils.relativeLabel(t.toLocalDate()).lowercase()
    return tr("%s alle %s", day, "%02d:%02d".format(java.util.Locale.ROOT, t.hour, t.minute))
}

@Composable
private fun OpenInNotion(url: String) {
    val context = LocalContext.current
    Spacer(Modifier.height(10.dp))
    Text(
        tr("Apri in Notion"),
        color = UnicumPrimary, style = UnicumType.Caption, fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
            .padding(vertical = 4.dp)
    )
}

@Composable
internal fun KindPill(kind: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(runKindColor(kind).copy(alpha = .25f))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(kind, color = UnicumDark, style = UnicumType.Caption, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun KindDot(kind: String?) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(runKindColor(kind ?: "")))
}

/** "Oggi", "Domani" oppure "Mar 10 Nov". */
internal fun dayLabel(r: PlannedRun, today: LocalDate): String? {
    val d = r.localDate ?: return null
    return when (d) {
        today -> tr("Oggi")
        today.plusDays(1) -> tr("Domani")
        else -> DateUtils.shortLabel(d)
    }
}
