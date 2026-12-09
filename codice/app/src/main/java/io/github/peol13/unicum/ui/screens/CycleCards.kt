package io.github.peol13.unicum.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Female
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.peol13.unicum.UnicumAppState
import io.github.peol13.unicum.data.Contraception
import io.github.peol13.unicum.data.CycleBody
import io.github.peol13.unicum.data.CycleDay
import io.github.peol13.unicum.data.CycleEngine
import io.github.peol13.unicum.data.CycleForecast
import io.github.peol13.unicum.data.CycleInsights
import io.github.peol13.unicum.data.CyclePhase
import io.github.peol13.unicum.data.CycleSettings
import io.github.peol13.unicum.data.CycleStore
import io.github.peol13.unicum.data.DateUtils
import io.github.peol13.unicum.data.Flow
import io.github.peol13.unicum.data.PhaseMetric
import io.github.peol13.unicum.i18n.I18n
import io.github.peol13.unicum.i18n.lfmt
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.i18n.trp
import io.github.peol13.unicum.ui.components.CardHeader
import io.github.peol13.unicum.ui.components.ExpandRow
import io.github.peol13.unicum.ui.components.UnicumButton
import io.github.peol13.unicum.ui.components.UnicumCard
import io.github.peol13.unicum.ui.components.UnicumChip
import io.github.peol13.unicum.ui.components.UnicumDatePickerDialog
import io.github.peol13.unicum.ui.components.UnicumDialog
import io.github.peol13.unicum.ui.components.rememberHaptics
import io.github.peol13.unicum.ui.sections.Gap
import io.github.peol13.unicum.ui.theme.CycleFertileColor
import io.github.peol13.unicum.ui.theme.CycleLutealColor
import io.github.peol13.unicum.ui.theme.CycleOvulationColor
import io.github.peol13.unicum.ui.theme.CyclePeriodColor
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumOnPrimary
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumSecondary
import io.github.peol13.unicum.ui.theme.UnicumSurface
import io.github.peol13.unicum.ui.theme.UnicumTrack
import io.github.peol13.unicum.ui.theme.UnicumType
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

// ------------------------------------------------------------------
// Colori e testi
// ------------------------------------------------------------------

/** Colore di un giorno del ciclo (anello, calendario, Diario). null = nessun colore (fase follicolare, non stimata). */
@Composable
internal fun cycleDayColor(day: CycleDay): Color? = when {
    day.isPeriod -> CyclePeriodColor
    day.isOvulation -> CycleOvulationColor
    day.phase == CyclePhase.FERTILE -> CycleFertileColor
    day.phase == CyclePhase.LUTEAL -> CycleLutealColor
    day.phase == CyclePhase.PILL_BREAK -> CyclePeriodColor.copy(alpha = .35f)
    day.phase == CyclePhase.PILL_ACTIVE -> UnicumSecondary.copy(alpha = .35f)
    else -> null
}

/** Colore della fase (per il pallino accanto al nome). */
@Composable
private fun phaseDotColor(phase: CyclePhase): Color = when (phase) {
    CyclePhase.MENSTRUAL -> CyclePeriodColor
    CyclePhase.FERTILE -> CycleFertileColor
    CyclePhase.LUTEAL -> CycleLutealColor
    CyclePhase.PILL_BREAK -> CyclePeriodColor.copy(alpha = .5f)
    CyclePhase.PILL_ACTIVE -> UnicumSecondary.copy(alpha = .6f)
    else -> UnicumTrack
}

private data class Headline(val caption: String, val big: String, val detail: String?)

/** "tra 5 giorni", "Domani", "Oggi". */
private fun inDays(n: Int): String = when (n) {
    0 -> tr("Oggi")
    1 -> tr("Domani")
    else -> trp(n, "tra %d giorno", "tra %d giorni")
}

private fun headline(f: CycleForecast, s: CycleSettings): Headline {
    val today = f.today.date
    val p = f.currentPeriod
    if (p != null && (p.ongoing || today in p)) {
        val n = CycleEngine.daysBetween(p.start, today) + 1
        val left = if (p.ongoing) CycleEngine.daysBetween(today, p.expectedEnd) else 0
        return Headline(
            if (s.method.hormonal) tr("Sanguinamento") else tr("Mestruazioni"),
            tr("Giorno %d", n),
            if (left > 0) trp(left, "Fine prevista tra %d giorno", "Fine prevista tra %d giorni") else null
        )
    }
    return when (s.method) {
        Contraception.NONE -> when {
            f.lateDays > 0 -> Headline(
                tr("Ciclo in ritardo"), trp(f.lateDays, "%d giorno", "%d giorni"),
                tr("Era previsto per %s", DateUtils.dayMonthLabel(today.minusDays(f.lateDays.toLong())))
            )
            f.nextStart == null || f.daysToNext == null -> Headline(tr("Prossimo ciclo"), "–", null)
            else -> Headline(tr("Prossimo ciclo"), inDays(f.daysToNext), DateUtils.shortLabel(f.nextStart))
        }
        Contraception.PILL, Contraception.PILL_CONTINUOUS -> {
            val next = f.nextStart
            val days = f.daysToNext
            if (next != null && days != null) {
                val length = CycleEngine.daysBetween(next, f.nextEnd ?: next) + 1
                Headline(tr("Prossimo sanguinamento"), inDays(days), DateUtils.shortLabel(next) + " · " + trp(length, "circa %d giorno", "circa %d giorni"))
            } else Headline(
                tr("Prossimo sanguinamento"), tr("Nessuno previsto"),
                if (s.method == Contraception.PILL_CONTINUOUS) tr("Se farai una pausa, segnala nelle impostazioni")
                else tr("Scrivi nelle impostazioni quando hai iniziato la confezione")
            )
        }
        Contraception.OTHER -> {
            val n = f.today.cycleDay
            Headline(tr("Dall'ultimo sanguinamento"), if (n != null) trp(n, "%d giorno", "%d giorni") else "–", null)
        }
    }
}

/** Riga sulla finestra fertile (solo senza contraccezione ormonale). */
private fun fertileLine(f: CycleForecast): String? {
    val ov = f.ovulation ?: return null
    val start = f.fertileStart ?: return null
    val end = f.fertileEnd ?: return null
    val today = f.today.date
    return when {
        today == ov -> tr("Ovulazione stimata oggi")
        !today.isBefore(start) && !today.isAfter(end) -> tr("Finestra fertile · ovulazione stimata %s", DateUtils.dayMonthLabel(ov))
        start.isAfter(today) -> {
            val n = CycleEngine.daysBetween(today, start)
            if (n == 1) tr("Finestra fertile da domani") else trp(n, "Finestra fertile tra %d giorno", "Finestra fertile tra %d giorni")
        }
        else -> null
    }
}

// ------------------------------------------------------------------
// Anello del ciclo (come Flo: un segmento per giorno, colorato per fase, pallino su oggi)
// ------------------------------------------------------------------

@Composable
internal fun CycleRing(f: CycleForecast, size: Dp, stroke: Dp, content: @Composable () -> Unit) {
    val data = CycleStore.data
    val method = data.settings.method
    val today = f.today
    val n = today.cycleDay
    val segmented = n != null && method != Contraception.PILL_CONTINUOUS && method != Contraception.OTHER
    val length = if (segmented) (today.cycleLength ?: f.stats.cycleLength).coerceAtLeast(n!!).coerceAtMost(60) else 0
    val start = if (segmented) today.date.minusDays(n!! - 1L) else null
    val track = UnicumTrack
    val marker = UnicumDark
    val surface = UnicumSurface
    val colors = (0 until length).map { i ->
        val day = CycleEngine.day(start!!.plusDays(i.toLong()), data, f.periods, f.stats, today.date)
        (cycleDayColor(day) ?: track).let { if (day.predicted) it.copy(alpha = it.alpha * .55f) else it }
    }
    val description = headline(f, data.settings).let { "${it.caption}: ${it.big}" }
    Box(Modifier.size(size).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = stroke.toPx()
            val inset = s / 2f + 3.dp.toPx()
            val arc = Size(this.size.width - 2 * inset, this.size.height - 2 * inset)
            val topLeft = Offset(inset, inset)
            if (colors.isEmpty()) {
                drawArc(track, -90f, 360f, false, topLeft, arc, style = Stroke(s, cap = StrokeCap.Round))
                return@Canvas
            }
            val sweep = 360f / colors.size
            val gap = minOf(3f, sweep * .28f)
            colors.forEachIndexed { i, c ->
                drawArc(c, -90f + i * sweep + gap / 2, sweep - gap, false, topLeft, arc, style = Stroke(s, cap = StrokeCap.Butt))
            }
            // Oggi: pallino sopra il segmento
            val angle = Math.toRadians((-90.0 + (n!! - .5) * sweep))
            val r = arc.width / 2f
            val center = Offset(this.size.width / 2f + r * kotlin.math.cos(angle).toFloat(), this.size.height / 2f + r * kotlin.math.sin(angle).toFloat())
            drawCircle(surface, radius = s * .78f, center = center)
            drawCircle(marker, radius = s * .78f, center = center, style = Stroke(2.dp.toPx()))
            drawCircle(marker, radius = s * .28f, center = center)
        }
        content()
    }
}

@Composable
private fun RingCenter(f: CycleForecast, big: Boolean) {
    val n = f.today.cycleDay
    val pill = CycleStore.settings.method == Contraception.PILL || CycleStore.settings.method == Contraception.PILL_CONTINUOUS
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            if (pill) tr("pillola") else tr("giorno"), color = UnicumDark.copy(alpha = .55f),
            style = if (big) UnicumType.Detail else UnicumType.Note
        )
        Text(
            n?.toString() ?: "–", color = UnicumDark,
            style = if (big) UnicumType.Display else UnicumType.Section, fontWeight = FontWeight.SemiBold
        )
        if (big && f.today.cycleLength != null && CycleStore.settings.method != Contraception.PILL_CONTINUOUS) {
            Text(tr("di %d", f.today.cycleLength), color = UnicumDark.copy(alpha = .45f), style = UnicumType.Caption)
        }
    }
}

@Composable
private fun PhaseLabel(phase: CyclePhase) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(phaseDotColor(phase)))
        Spacer(Modifier.width(6.dp))
        Text(phase.label, color = UnicumDark, style = UnicumType.Detail, fontWeight = FontWeight.Medium)
    }
}

/** Il riepilogo di oggi è da mostrare: c'è almeno un ciclo segnato o la pillola è impostata. */
private fun hasSomething(f: CycleForecast, s: CycleSettings): Boolean =
    f.hasData || (s.method == Contraception.PILL && s.pillStart != null) || (s.method == Contraception.PILL_CONTINUOUS && s.pillStart != null)

// ------------------------------------------------------------------
// Card della Home
// ------------------------------------------------------------------

/** Card "Ciclo" della Home: anello del ciclo, quando arriva il prossimo, fase di oggi e un'azione rapida. */
@Composable
fun CycleHomeCard(onDetails: () -> Unit) {
    val data = CycleStore.data
    val today = DateUtils.today()
    val f = remember(data, today) { CycleEngine.forecast(data, today) }
    var setup by remember { mutableStateOf(false) }
    if (setup) CycleSetupDialog(onDismiss = { setup = false })

    UnicumCard(onClick = onDetails) {
        CardHeader(Icons.Rounded.Female, tr("Ciclo"), action = tr("Dettagli"), onAction = onDetails)
        Spacer(Modifier.height(12.dp))
        if (!hasSomething(f, data.settings)) {
            Text(
                tr("Segna il primo giorno dell'ultimo ciclo: vedrai la fase di oggi, quando arriva il prossimo e come cambiano sonno, HRV e temperatura."),
                color = UnicumDark.copy(alpha = .65f), style = UnicumType.Caption, lineHeight = 17.sp
            )
            Spacer(Modifier.height(12.dp))
            UnicumButton(tr("Imposta il ciclo"), onClick = { setup = true })
            return@UnicumCard
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            CycleRing(f, 108.dp, 9.dp) { RingCenter(f, big = false) }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                val h = headline(f, data.settings)
                Text(h.caption, color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption)
                Text(h.big, color = UnicumDark, style = UnicumType.Section, fontWeight = FontWeight.SemiBold)
                h.detail?.let { Text(it, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption) }
                Spacer(Modifier.height(8.dp))
                PhaseLabel(f.today.phase)
                fertileLine(f)?.let {
                    Spacer(Modifier.height(2.dp))
                    Text(it, color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        CycleQuickActions(f)
    }
}

/** "È iniziato oggi" oppure, a ciclo in corso, "È finito". */
@Composable
private fun CycleQuickActions(f: CycleForecast, fullButton: Boolean = false) {
    val haptics = rememberHaptics()
    var ending by remember { mutableStateOf(false) }
    if (ending) EndPeriodDialog(f, onDismiss = { ending = false })
    val ongoing = f.currentPeriod?.ongoing == true
    val inPeriod = f.today.isPeriod && !f.today.predicted
    val label = when {
        ongoing -> tr("È finito")
        inPeriod -> null
        CycleStore.settings.method.hormonal -> tr("Sanguinamento iniziato oggi")
        else -> tr("Ciclo iniziato oggi")
    } ?: return
    val action = {
        haptics.confirm()
        if (ongoing) ending = true else CycleStore.startPeriod(f.today.date)
    }
    if (fullButton) UnicumButton(label, onClick = action)
    else UnicumChip(if (ongoing) label else "+ $label", selected = false, onClick = action, compact = true)
}

/** Fine delle mestruazioni: oggi o ieri (gli altri giorni dal calendario). */
@Composable
private fun EndPeriodDialog(f: CycleForecast, onDismiss: () -> Unit) {
    val today = f.today.date
    val start = f.currentPeriod?.start ?: today
    UnicumDialog(onDismiss = onDismiss) {
        Text(tr("Quando è stato l'ultimo giorno?"), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
        Text(tr("Per gli altri giorni tocca il giorno nel calendario del ciclo."), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption, lineHeight = 17.sp)
        UnicumButton(tr("Oggi"), onClick = { CycleStore.endPeriod(today); onDismiss() })
        if (today.minusDays(1) >= start) {
            UnicumButton(tr("Ieri"), onClick = { CycleStore.endPeriod(today.minusDays(1)); onDismiss() })
        }
        TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text(tr("Annulla"), color = UnicumDark.copy(alpha = .7f)) }
    }
}

// ------------------------------------------------------------------
// Pagina del ciclo (dettaglio dalla Home)
// ------------------------------------------------------------------

/** Contenuto della pagina "Ciclo": anello grande, date previste, calendario, numeri, incroci con il corpo, impostazioni. */
@Composable
fun CycleDetail() {
    val data = CycleStore.data
    val today = DateUtils.today()
    val f = remember(data, today) { CycleEngine.forecast(data, today) }
    var setup by remember { mutableStateOf(false) }
    if (setup) CycleSetupDialog(onDismiss = { setup = false })

    if (!hasSomething(f, data.settings)) {
        UnicumCard {
            CardHeader(Icons.Rounded.Female, tr("Ciclo"))
            Spacer(Modifier.height(10.dp))
            Text(
                tr("Segna il primo giorno dell'ultimo ciclo: vedrai la fase di oggi, quando arriva il prossimo e come cambiano sonno, HRV e temperatura."),
                color = UnicumDark.copy(alpha = .65f), style = UnicumType.Caption, lineHeight = 17.sp
            )
            Spacer(Modifier.height(12.dp))
            UnicumButton(tr("Imposta il ciclo"), onClick = { setup = true })
        }
        Gap()
        CycleSettingsCard()
        return
    }

    // Anello grande
    UnicumCard {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            val h = headline(f, data.settings)
            CycleRing(f, 220.dp, 16.dp) { RingCenter(f, big = true) }
            Spacer(Modifier.height(14.dp))
            Text(h.caption, color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail)
            Text(h.big, color = UnicumDark, style = UnicumType.Hero, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            h.detail?.let { Text(it, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Detail, textAlign = TextAlign.Center) }
            Spacer(Modifier.height(10.dp))
            PhaseLabel(f.today.phase)
            Spacer(Modifier.height(4.dp))
            Text(f.today.phase.tip, color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption, textAlign = TextAlign.Center, lineHeight = 17.sp)
        }
        Spacer(Modifier.height(14.dp))
        CycleQuickActions(f, fullButton = true)
    }
    Gap()
    KeyDatesCard(f, data.settings)
    Gap()
    CycleCalendarCard(f)
    Gap()
    CycleNumbersCard(f)
    Gap()
    CycleBodyCard()
    Gap()
    CycleSettingsCard()
    Spacer(Modifier.height(10.dp))
    Text(
        tr("Le date sono stime fatte sui cicli che segni: non sono un metodo contraccettivo né un parere medico."),
        color = UnicumDark.copy(alpha = .45f), style = UnicumType.Note, lineHeight = 15.sp, modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
private fun DateTile(label: String, value: String, detail: String?, color: Color, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = .14f)).padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
            Text(label, color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption)
        }
        Spacer(Modifier.height(4.dp))
        Text(value, color = UnicumDark, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold)
        detail?.let { Text(it, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Note, lineHeight = 15.sp) }
    }
}

/** Le prossime date: ciclo (o sanguinamento con la pillola), ovulazione e finestra fertile. */
@Composable
private fun KeyDatesCard(f: CycleForecast, s: CycleSettings) {
    val tiles = mutableListOf<@Composable (Modifier) -> Unit>()
    val periodColor = CyclePeriodColor
    val fertileColor = CycleFertileColor
    val ovColor = CycleOvulationColor
    f.nextStart?.let { start ->
        val end = f.nextEnd ?: start
        tiles += { m ->
            DateTile(
                if (s.method.hormonal) tr("Sanguinamento") else tr("Prossimo ciclo"),
                DateUtils.dayMonthLabel(start) + if (end != start) " – " + DateUtils.dayMonthLabel(end) else "",
                f.daysToNext?.let { inDays(it) }, periodColor, m
            )
        }
    }
    f.ovulation?.let { ov ->
        tiles += { m -> DateTile(tr("Ovulazione"), DateUtils.dayMonthLabel(ov), tr("stima"), ovColor, m) }
    }
    if (f.fertileStart != null && f.fertileEnd != null) {
        tiles += { m ->
            DateTile(tr("Finestra fertile"), DateUtils.dayMonthLabel(f.fertileStart) + " – " + DateUtils.dayMonthLabel(f.fertileEnd), tr("stima"), fertileColor, m)
        }
    }
    if (s.method == Contraception.PILL && s.pillStart != null) {
        val day = f.today.cycleDay
        if (day != null) {
            val toPause = s.pillActive - day + 1
            tiles += { m ->
                DateTile(
                    tr("Pausa"),
                    if (toPause > 0) inDays(toPause) else tr("In corso"),
                    tr("confezione %d + %d", s.pillActive, s.pillPause), CyclePeriodColor.copy(alpha = .6f), m
                )
            }
        }
    }
    if (tiles.isEmpty()) return
    UnicumCard {
        CardHeader(Icons.Rounded.Timeline, tr("Prossime date"))
        Spacer(Modifier.height(12.dp))
        tiles.chunked(2).forEachIndexed { i, row ->
            if (i > 0) Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { it(Modifier.weight(1f)) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

// ------------------------------------------------------------------
// Calendario del ciclo: giorni segnati, previsioni tratteggiate, tocco per modificare
// ------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CycleCalendarCard(f: CycleForecast) {
    val data = CycleStore.data
    val today = f.today.date
    val haptics = rememberHaptics()
    var month by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    val ym = YearMonth.parse(month)
    val max = YearMonth.from(today).plusMonths(3)
    var editing by remember { mutableStateOf<LocalDate?>(null) }
    editing?.let { CycleDayDialog(it, onDismiss = { editing = null }) }

    UnicumCard(padding = 12.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { haptics.tick(); month = ym.minusMonths(1).toString() }) {
                Icon(Icons.Rounded.ChevronLeft, tr("Mese precedente"), tint = UnicumPrimary, modifier = Modifier.size(28.dp))
            }
            Text(
                ym.format(DateTimeFormatter.ofPattern("LLLL yyyy", I18n.locale)).replaceFirstChar { it.uppercase(I18n.locale) },
                color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
            )
            val canNext = ym < max
            IconButton(onClick = { haptics.tick(); month = ym.plusMonths(1).toString() }, enabled = canNext) {
                Icon(Icons.Rounded.ChevronRight, tr("Mese successivo"), tint = if (canNext) UnicumPrimary else UnicumDark.copy(alpha = .25f), modifier = Modifier.size(28.dp))
            }
        }
        val monday = DateUtils.weekStart(ym.atDay(1))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            DateUtils.weekDays(monday).forEach {
                Text(DateUtils.weekdayInitial(it), color = UnicumDark.copy(alpha = .5f), style = UnicumType.Caption, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(6.dp))
        val lead = ym.atDay(1).dayOfWeek.value - 1
        val cells = List<LocalDate?>(lead) { null } + (1..ym.lengthOfMonth()).map { ym.atDay(it) }
        val all = cells + List((7 - cells.size % 7) % 7) { null }
        all.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth().padding(bottom = 5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                week.forEach { date ->
                    Box(Modifier.weight(1f).aspectRatio(1f)) {
                        if (date != null) {
                            val info = CycleEngine.day(date, data, f.periods, f.stats, today)
                            CycleDayCell(info, isToday = date == today, onClick = if (date.isAfter(today)) null else ({ haptics.tick(); editing = date }))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        val period = CyclePeriodColor
        val fertile = CycleFertileColor
        val ov = CycleOvulationColor
        val luteal = CycleLutealColor
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LegendItem(period, tr("mestruazioni"))
            LegendItem(period, tr("previste"), dashed = true)
            if (!data.settings.method.hormonal) {
                LegendItem(fertile.copy(alpha = .45f), tr("finestra fertile"))
                LegendItem(ov, tr("ovulazione"))
                LegendItem(luteal.copy(alpha = .45f), tr("luteale"))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(tr("Tocca un giorno passato per segnarlo o cambiarlo."), color = UnicumDark.copy(alpha = .5f), style = UnicumType.Note, lineHeight = 15.sp)
    }
}

@Composable
private fun LegendItem(color: Color, label: String, dashed: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(10.dp).clip(RoundedCornerShape(3.dp))
                .then(if (dashed) Modifier.border(1.5.dp, color, RoundedCornerShape(3.dp)) else Modifier.background(color))
        )
        Spacer(Modifier.width(4.dp))
        Text(label, color = UnicumDark.copy(alpha = .6f), style = UnicumType.Note)
    }
}

@Composable
private fun CycleDayCell(info: CycleDay, isToday: Boolean, onClick: (() -> Unit)?) {
    val shape = RoundedCornerShape(10.dp)
    val period = CyclePeriodColor
    val base = cycleDayColor(info)
    val fill: Color? = when {
        info.isPeriod && !info.predicted -> period.copy(alpha = .8f)
        info.isPeriod -> null
        info.isOvulation -> base?.copy(alpha = if (info.predicted) .5f else .75f)
        base != null -> base.copy(alpha = if (info.predicted) .18f else .3f)
        else -> null
    }
    val dashed = info.isPeriod && info.predicted
    val textColor = if (info.predicted && !dashed) UnicumDark.copy(alpha = .55f) else UnicumDark
    val primary = UnicumPrimary
    Box(
        Modifier.fillMaxSize().clip(shape)
            .background(fill ?: UnicumTrack.copy(alpha = if (info.predicted) .25f else .5f))
            .drawBehind {
                if (dashed) drawRoundRect(
                    period, cornerRadius = CornerRadius(10.dp.toPx()),
                    style = Stroke(1.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx())))
                )
            }
            .then(if (isToday) Modifier.border(2.dp, primary, shape) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(
            info.date.dayOfMonth.toString(), color = textColor, style = UnicumType.Detail,
            fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

/** Un giorno passato toccato nel calendario: segnarlo come mestruazioni, il flusso, la fine o toglierlo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CycleDayDialog(date: LocalDate, onDismiss: () -> Unit) {
    val data = CycleStore.data
    val today = DateUtils.today()
    val periods = CycleEngine.periods(data, today)
    val period = periods.firstOrNull { date in it }
    UnicumDialog(onDismiss = onDismiss) {
        Text(DateUtils.fullLabel(date), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
        if (period == null) {
            Text(tr("Nessuna mestruazione segnata in questo giorno."), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption, lineHeight = 17.sp)
            UnicumButton(tr("Segna come mestruazioni"), onClick = { CycleStore.markDay(date); onDismiss() })
        } else {
            val n = CycleEngine.daysBetween(period.start, date) + 1
            Text(
                tr("Giorno %d delle mestruazioni", n) + if (period.endEstimated && !period.ongoing) " · " + tr("fine stimata") else "",
                color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption, lineHeight = 17.sp
            )
            Text(tr("Flusso"), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium)
            val current = CycleEngine.flowOf(data, date)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Flow.entries.forEach { fl ->
                    UnicumChip(fl.label, selected = fl == current, onClick = { CycleStore.setFlow(date, if (fl == current) null else fl) }, compact = true)
                }
            }
            if (date != period.end || period.ongoing || period.endEstimated) {
                UnicumButton(tr("È l'ultimo giorno"), onClick = { CycleStore.endPeriod(date); onDismiss() })
            }
            TextButton(onClick = { CycleStore.unmarkDay(date); onDismiss() }) {
                Text(
                    if (date == period.start || date == period.end) tr("Togli questo giorno") else tr("Togli da questo giorno in poi"),
                    color = CyclePeriodColor, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold
                )
            }
        }
        TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text(tr("Chiudi"), color = UnicumPrimary) }
    }
}

// ------------------------------------------------------------------
// Numeri del ciclo e storico
// ------------------------------------------------------------------

@Composable
private fun CycleNumbersCard(f: CycleForecast) {
    val s = f.stats
    val hormonal = CycleStore.settings.method.hormonal
    UnicumCard {
        CardHeader(Icons.Rounded.Insights, tr("I tuoi numeri"))
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!hormonal) NumberTile(tr("ciclo medio"), trp(s.cycleLength, "%d giorno", "%d giorni"), Modifier.weight(1f))
            NumberTile(
                if (hormonal) tr("sanguinamento") else tr("mestruazioni"),
                trp(if (hormonal) CycleEngine.pillBleedDays(CycleStore.data, f.periods) else s.periodLength, "%d giorno", "%d giorni"),
                Modifier.weight(1f)
            )
            if (!hormonal) NumberTile(
                tr("regolarità"),
                when (s.regular) { true -> tr("regolare"); false -> tr("irregolare"); null -> "–" },
                Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            when {
                hormonal -> tr("Con la contraccezione ormonale il sanguinamento non è un vero ciclo: le medie contano solo quello che segni.")
                !s.fromHistory -> tr("Per ora valgono le durate che hai scritto: dopo due cicli segnati l'app usa le tue medie.")
                s.variation != null -> tr("Media degli ultimi %d cicli: variano di %s.", s.lengths.size, trp(s.variation, "%d giorno", "%d giorni"))
                else -> tr("Media dell'ultimo ciclo completo: con più cicli segnati la stima migliora.")
            },
            color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption, lineHeight = 17.sp
        )
        // Storico: un'asta per ciclo, rosa = mestruazioni
        val history = f.periods.zipWithNext().takeLast(6).reversed()
        if (history.isNotEmpty()) {
            var open by remember { mutableStateOf(false) }
            ExpandRow(open, tr("Cicli passati"), { open = !open })
            if (open) {
                Spacer(Modifier.height(8.dp))
                val longest = history.maxOf { CycleEngine.daysBetween(it.first.start, it.second.start) }.coerceAtLeast(1)
                val period = CyclePeriodColor
                val track = UnicumTrack
                history.forEach { (p, next) ->
                    val length = CycleEngine.daysBetween(p.start, next.start)
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(DateUtils.dayMonthLabel(p.start), color = UnicumDark.copy(alpha = .7f), style = UnicumType.Caption, modifier = Modifier.width(56.dp))
                        Canvas(Modifier.weight(1f).height(10.dp)) {
                            val w = size.width * length / longest
                            drawRoundRect(track, size = Size(w, size.height), cornerRadius = CornerRadius(size.height / 2))
                            drawRoundRect(period, size = Size(w * p.length / length.coerceAtLeast(1), size.height), cornerRadius = CornerRadius(size.height / 2))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(trp(length, "%d giorno", "%d giorni"), color = UnicumDark, style = UnicumType.Caption, modifier = Modifier.width(64.dp), textAlign = TextAlign.End)
                    }
                }
            }
        }
    }
}

@Composable
private fun NumberTile(label: String, value: String, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(UnicumAccent.copy(alpha = .18f)).padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, color = UnicumDark, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(label, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Note, textAlign = TextAlign.Center)
    }
}

// ------------------------------------------------------------------
// Ciclo e corpo: incroci con HRV, sonno, temperatura, prontezza e allenamenti
// ------------------------------------------------------------------

private fun shortPhase(phase: CyclePhase): String = when (phase) {
    CyclePhase.MENSTRUAL -> tr("Mestr.")
    CyclePhase.FOLLICULAR -> tr("Follic.")
    CyclePhase.FERTILE -> tr("Fertile")
    CyclePhase.LUTEAL -> tr("Luteale")
    CyclePhase.PILL_ACTIVE -> tr("Pillola")
    CyclePhase.PILL_BREAK -> tr("Pausa")
    CyclePhase.UNKNOWN -> "–"
}

@Composable
private fun CycleBodyCard() {
    val context = LocalContext.current
    val data = CycleStore.data
    val body by produceState<CycleBody?>(null, data, UnicumAppState.health) { value = CycleInsights.load(context, data) }
    UnicumCard {
        CardHeader(Icons.Rounded.MonitorHeart, tr("Ciclo e corpo"))
        Spacer(Modifier.height(8.dp))
        val b = body
        if (b == null || b.isEmpty) {
            Text(
                if (data.settings.method == Contraception.OTHER) tr("Con questo metodo le fasi non si stimano: qui compariranno solo con la pillola o senza contraccezione ormonale.")
                else tr("Dopo un ciclo completo con sonno e HRV da Health Connect vedrai come cambiano nelle varie fasi."),
                color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption, lineHeight = 17.sp
            )
            return@UnicumCard
        }
        Text(
            tr("Media dei giorni di ogni fase, rispetto alla tua media (%s).", trp(b.cycles.coerceAtLeast(1), "%d ciclo", "%d cicli")),
            color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption, lineHeight = 17.sp
        )
        Spacer(Modifier.height(10.dp))
        // Intestazione: le fasi
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.width(92.dp))
            b.phases.forEach { ph ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(phaseDotColor(ph)))
                    Text(shortPhase(ph), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Note, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        b.hrv?.let { MetricRow("HRV", it, b.phases) { v, all -> signedPct(v, all) } }
        b.sleepMinutes?.let { MetricRow(tr("Sonno"), it, b.phases) { v, all -> signedMinutes(v - all) } }
        b.temperature?.let { MetricRow(tr("Temperatura"), it, b.phases) { v, all -> lfmt("%+.2f°", v - all) } }
        b.readiness?.let { MetricRow(tr("Prontezza"), it, b.phases) { v, all -> lfmt("%+.0f", v - all) } }
        b.trainingMinutes?.let { MetricRow(tr("Allenamento"), it, b.phases) { v, _ -> tr("%d min", Math.round(v).toInt()) } }

        insight(b)?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = UnicumDark.copy(alpha = .75f), style = UnicumType.Caption, lineHeight = 17.sp)
        }
        if (b.tempCurrent.size >= 3) {
            Spacer(Modifier.height(14.dp))
            Text(tr("Temperatura notturna nel ciclo"), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            TempChart(b.tempCurrent, b.tempPrevious, CycleStore.forecast().stats.cycleLength)
        }
    }
}

private fun signedPct(v: Double, all: Double): String {
    if (all <= 0) return "–"
    val p = Math.round((v - all) / all * 100).toInt()
    return "${if (p >= 0) "+" else ""}$p%"
}

private fun signedMinutes(m: Double): String {
    val r = Math.round(m).toInt()
    return "${if (r >= 0) "+" else "−"}${kotlin.math.abs(r)}′"
}

@Composable
private fun MetricRow(label: String, m: PhaseMetric, phases: List<CyclePhase>, format: (Double, Double) -> String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = UnicumDark, style = UnicumType.Detail, modifier = Modifier.width(92.dp), maxLines = 1)
        phases.forEach { ph ->
            val v = m.of(ph)
            Text(
                v?.let { format(it.mean, m.overall) } ?: "–",
                color = if (v == null) UnicumDark.copy(alpha = .35f) else UnicumDark,
                style = UnicumType.Detail, textAlign = TextAlign.Center, modifier = Modifier.weight(1f), maxLines = 1
            )
        }
    }
}

/** Una frase sulla differenza più evidente (HRV o temperatura nella fase luteale, o con la pillola). */
private fun insight(b: CycleBody): String? {
    b.hrv?.let { m ->
        val worst = m.values.minByOrNull { it.mean } ?: return@let
        val pct = Math.round((worst.mean - m.overall) / m.overall * 100).toInt()
        if (pct <= -5) return tr("La tua HRV è più bassa del %d%% nella fase \"%s\": in quei giorni un calo non vuol dire per forza poco recupero.", -pct, worst.phase.label)
    }
    b.temperature?.let { m ->
        val hot = m.values.maxByOrNull { it.mean } ?: return@let
        val diff = hot.mean - m.overall
        if (diff >= .1) return tr("La temperatura notturna è più alta di %s °C nella fase \"%s\".", lfmt("%.1f", diff), hot.phase.label)
    }
    return null
}

/** Temperatura notturna per giorno del ciclo: ciclo attuale pieno, precedente tenue. */
@Composable
private fun TempChart(current: Map<Int, Double>, previous: Map<Int, Double>, cycleLength: Int) {
    val lineNow = UnicumPrimary
    val linePrev = UnicumDark.copy(alpha = .25f)
    val luteal = CycleLutealColor.copy(alpha = .16f)
    val ovDay = CycleEngine.ovulationDay(cycleLength)
    val maxDay = maxOf(cycleLength, current.keys.maxOrNull() ?: 0, previous.keys.maxOrNull() ?: 0)
    val all = current.values + previous.values
    val lo = all.min() - .1
    val hi = all.max() + .1
    Canvas(Modifier.fillMaxWidth().height(110.dp)) {
        fun x(day: Int) = (day - 1f) / (maxDay - 1).coerceAtLeast(1) * size.width
        fun y(v: Double) = (size.height - ((v - lo) / (hi - lo)) * size.height).toFloat()
        drawRect(luteal, topLeft = Offset(x(ovDay + 1), 0f), size = Size(size.width - x(ovDay + 1), size.height))
        fun line(points: Map<Int, Double>, color: Color, width: Float) {
            val sorted = points.toSortedMap().entries.toList()
            if (sorted.size < 2) return
            val path = Path()
            sorted.forEachIndexed { i, (d, v) -> if (i == 0) path.moveTo(x(d), y(v)) else path.lineTo(x(d), y(v)) }
            drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round))
        }
        line(previous, linePrev, 2.dp.toPx())
        line(current, lineNow, 2.5.dp.toPx())
        current.toSortedMap().entries.lastOrNull()?.let { (d, v) -> drawCircle(lineNow, 4.dp.toPx(), Offset(x(d), y(v))) }
    }
    Row(Modifier.fillMaxWidth()) {
        Text(tr("giorno 1"), color = UnicumDark.copy(alpha = .5f), style = UnicumType.Note, modifier = Modifier.weight(1f))
        Text(tr("fase luteale"), color = UnicumDark.copy(alpha = .5f), style = UnicumType.Note)
    }
    Text(tr("Linea scura: ciclo attuale · chiara: ciclo precedente"), color = UnicumDark.copy(alpha = .45f), style = UnicumType.Note, lineHeight = 15.sp)
}

// ------------------------------------------------------------------
// Prima impostazione e impostazioni
// ------------------------------------------------------------------

/** Prima impostazione: quando è iniziato l'ultimo ciclo, le durate tipiche e la contraccezione. */
@Composable
fun CycleSetupDialog(onDismiss: () -> Unit) {
    val today = DateUtils.today()
    var start by remember { mutableStateOf(today.minusDays(7)) }
    var picking by remember { mutableStateOf(false) }
    var cycle by remember { mutableStateOf(CycleStore.settings.cycleDays) }
    var period by remember { mutableStateOf(CycleStore.settings.periodDays) }
    var method by remember { mutableStateOf(CycleStore.settings.method) }
    var pillStart by remember { mutableStateOf<LocalDate?>(null) }
    var pickingPill by remember { mutableStateOf(false) }
    if (picking) UnicumDatePickerDialog(start, onDismiss = { picking = false }, onPick = { start = it }, min = today.minusYears(1), max = today)
    if (pickingPill) UnicumDatePickerDialog(pillStart ?: today, onDismiss = { pickingPill = false }, onPick = { pillStart = it }, min = today.minusYears(1), max = today)

    UnicumDialog(onDismiss = onDismiss) {
        Text(tr("Imposta il ciclo"), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
        Text(tr("Quando è iniziato l'ultimo ciclo?"), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium)
        UnicumChip(DateUtils.fullLabel(start), selected = true, onClick = { picking = true })
        Stepper(tr("Durata del ciclo"), cycle, CycleEngine.MIN_CYCLE..45, tr("Di solito tra 21 e 35 giorni")) { cycle = it }
        Stepper(tr("Durata delle mestruazioni"), period, 2..10, null) { period = it }
        Text(tr("Contraccezione"), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium)
        MethodChoice(method) { method = it }
        if (method == Contraception.PILL || method == Contraception.PILL_CONTINUOUS) {
            Text(tr("Primo giorno della confezione attuale"), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium)
            UnicumChip(pillStart?.let { DateUtils.fullLabel(it) } ?: tr("Scegli il giorno"), selected = pillStart != null, onClick = { pickingPill = true })
        }
        Text(tr("Restano solo sul telefono e nel tuo backup."), color = UnicumDark.copy(alpha = .5f), style = UnicumType.Note, lineHeight = 15.sp)
        UnicumButton(tr("Salva"), onClick = {
            CycleStore.updateSettings {
                it.copy(enabled = true, cycleDays = cycle, periodDays = period, contraception = method.name, pillStart = pillStart?.toString() ?: it.pillStart)
            }
            CycleStore.startPeriod(start)
            onDismiss()
        })
        TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text(tr("Annulla"), color = UnicumDark.copy(alpha = .7f)) }
    }
}

@Composable
private fun Stepper(label: String, value: Int, range: IntRange, hint: String?, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium)
            hint?.let { Text(it, color = UnicumDark.copy(alpha = .5f), style = UnicumType.Note, lineHeight = 15.sp) }
        }
        StepButton(Icons.Rounded.Remove, tr("Meno"), enabled = value > range.first) { onChange(value - 1) }
        Text(trp(value, "%d giorno", "%d giorni"), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, modifier = Modifier.width(78.dp))
        StepButton(Icons.Rounded.Add, tr("Più"), enabled = value < range.last) { onChange(value + 1) }
    }
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(UnicumAccent.copy(alpha = if (enabled) .35f else .12f))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) { Icon(icon, description, tint = if (enabled) UnicumPrimary else UnicumDark.copy(alpha = .3f), modifier = Modifier.size(20.dp)) }
}

@Composable
private fun MethodChoice(selected: Contraception, onSelect: (Contraception) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Contraception.entries.forEach { m ->
            val on = m == selected
            val shape = RoundedCornerShape(14.dp)
            Column(
                Modifier.fillMaxWidth().clip(shape)
                    .background(if (on) UnicumPrimary.copy(alpha = .1f) else UnicumSurface)
                    .border(if (on) 1.5.dp else 1.dp, if (on) UnicumPrimary else UnicumAccent.copy(alpha = .6f), shape)
                    .clickable { onSelect(m) }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(m.label, color = UnicumDark, style = UnicumType.Body, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
                Text(m.detail, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption, lineHeight = 17.sp)
            }
        }
    }
}

/** Impostazioni del ciclo: in fondo alla pagina del ciclo e nel Profilo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CycleSettingsCard(startOpen: Boolean = false) {
    val s = CycleStore.settings
    val today = DateUtils.today()
    var open by rememberSaveable { mutableStateOf(startOpen) }
    var pickingPill by remember { mutableStateOf(false) }
    var pickingPause by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    if (pickingPill) UnicumDatePickerDialog(
        s.pillStart?.let { LocalDate.parse(it) } ?: today, onDismiss = { pickingPill = false },
        onPick = { d -> CycleStore.updateSettings { it.copy(pillStart = d.toString()) } }, min = today.minusYears(2), max = today
    )
    if (pickingPause) UnicumDatePickerDialog(
        s.pauseFrom?.let { LocalDate.parse(it) } ?: today, onDismiss = { pickingPause = false },
        onPick = { d -> CycleStore.updateSettings { it.copy(pauseFrom = d.toString()) } }, min = today.minusMonths(2), max = today.plusYears(1)
    )
    if (confirmClear) UnicumDialog(onDismiss = { confirmClear = false }) {
        Text(tr("Cancellare i giorni segnati?"), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
        Text(tr("Tutti i cicli e i flussi segnati spariscono da questo telefono (le impostazioni restano). Non si può annullare, salvo da un backup."),
            color = UnicumDark.copy(alpha = .65f), style = UnicumType.Caption, lineHeight = 17.sp)
        UnicumButton(tr("Cancella"), onClick = { CycleStore.clearDays(); confirmClear = false })
        TextButton(onClick = { confirmClear = false }, modifier = Modifier.align(Alignment.End)) { Text(tr("Annulla"), color = UnicumDark.copy(alpha = .7f)) }
    }

    UnicumCard {
        CardHeader(Icons.Rounded.Settings, tr("Impostazioni del ciclo"))
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Segui il ciclo"), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium)
                Text(tr("Card nella Home, calendario nel Diario e incroci con sonno e allenamenti"), color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption, lineHeight = 17.sp)
            }
            Spacer(Modifier.width(10.dp))
            Switch(
                checked = CycleStore.enabled, onCheckedChange = { CycleStore.setEnabled(it) },
                colors = SwitchDefaults.colors(checkedThumbColor = UnicumOnPrimary, checkedTrackColor = UnicumPrimary, uncheckedTrackColor = UnicumAccent.copy(alpha = .3f))
            )
        }
        if (!CycleStore.enabled) return@UnicumCard
        ExpandRow(open, tr("Durate e contraccezione"), { open = !open })
        if (!open) return@UnicumCard
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Stepper(tr("Durata del ciclo"), s.cycleDays, CycleEngine.MIN_CYCLE..45, tr("Vale finché non hai due cicli segnati")) { v ->
                CycleStore.updateSettings { it.copy(cycleDays = v) }
            }
            Stepper(tr("Durata delle mestruazioni"), s.periodDays, 2..10, tr("Vale finché non segni la fine di un ciclo")) { v ->
                CycleStore.updateSettings { it.copy(periodDays = v) }
            }
            Text(tr("Contraccezione"), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium)
            MethodChoice(s.method) { m -> CycleStore.updateSettings { it.copy(contraception = m.name) } }
            if (s.method == Contraception.PILL || s.method == Contraception.PILL_CONTINUOUS) {
                Text(tr("Primo giorno della confezione attuale"), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium)
                UnicumChip(s.pillStart?.let { DateUtils.fullLabel(LocalDate.parse(it)) } ?: tr("Scegli il giorno"), selected = s.pillStart != null, onClick = { pickingPill = true })
            }
            if (s.method == Contraception.PILL) {
                Text(tr("Schema"), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(21 to 7, 24 to 4, 26 to 2).forEach { (a, p) ->
                        UnicumChip(tr("%d + %d giorni", a, p), selected = s.pillActive == a && s.pillPause == p,
                            onClick = { CycleStore.updateSettings { it.copy(pillActive = a, pillPause = p) } }, compact = true)
                    }
                }
            }
            if (s.method == Contraception.PILL_CONTINUOUS) {
                Text(tr("Pausa in programma"), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium)
                Text(tr("Se smetti per qualche giorno, il sanguinamento arriva di solito 2–3 giorni dopo."), color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption, lineHeight = 17.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UnicumChip(s.pauseFrom?.let { DateUtils.fullLabel(LocalDate.parse(it)) } ?: tr("Nessuna"), selected = s.pauseFrom != null, onClick = { pickingPause = true })
                    if (s.pauseFrom != null) UnicumChip(tr("Togli"), selected = false, onClick = { CycleStore.updateSettings { it.copy(pauseFrom = null) } })
                }
            }
            if (CycleStore.data.periods.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }) {
                    Text(tr("Cancella i giorni segnati"), color = CyclePeriodColor, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

// ------------------------------------------------------------------
// Diario: riga del ciclo nel giorno scelto
// ------------------------------------------------------------------

/** "Ciclo · giorno 5 · Fase follicolare" per un giorno passato del Diario; niente se non c'è niente da dire. */
@Composable
internal fun CycleDiaryLine(date: LocalDate, onClick: () -> Unit) {
    if (!CycleStore.enabled) return
    val today = DateUtils.today()
    if (date.isAfter(today)) return
    val data = CycleStore.data
    val f = remember(data, today) { CycleEngine.forecast(data, today) }
    if (!hasSomething(f, data.settings)) return
    val info = CycleEngine.day(date, data, f.periods, f.stats, today)
    if (info.phase == CyclePhase.UNKNOWN && !info.isPeriod) return
    val parts = buildList {
        info.cycleDay?.let { add(if (data.settings.method == Contraception.PILL) tr("pillola %d", it) else tr("giorno %d", it)) }
        add(info.phase.label)
        if (info.isOvulation) add(tr("ovulazione stimata"))
        CycleEngine.flowOf(data, date)?.let { add(tr("flusso %s", it.label.lowercase(I18n.locale))) }
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(phaseDotColor(info.phase).copy(alpha = .14f))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(phaseDotColor(info.phase)))
        Spacer(Modifier.width(8.dp))
        Text(tr("Ciclo") + " · " + parts.joinToString(" · "), color = UnicumDark, style = UnicumType.Caption, modifier = Modifier.weight(1f))
        Icon(Icons.Rounded.ChevronRight, null, tint = UnicumDark.copy(alpha = .4f), modifier = Modifier.size(18.dp))
    }
    Spacer(Modifier.height(10.dp))
}
