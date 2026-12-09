package io.github.peol13.unicum.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.peol13.unicum.data.DateUtils
import io.github.peol13.unicum.data.DiaryColorMode
import io.github.peol13.unicum.data.DiaryDay
import io.github.peol13.unicum.data.DiaryLevel
import io.github.peol13.unicum.data.DiaryMonth
import io.github.peol13.unicum.data.UserSettings
import io.github.peol13.unicum.i18n.I18n
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.ui.components.DeficitGreen
import io.github.peol13.unicum.ui.components.DeficitRed
import io.github.peol13.unicum.ui.components.DeficitYellow
import io.github.peol13.unicum.ui.components.UnicumCard
import io.github.peol13.unicum.ui.components.UnicumSegmented
import io.github.peol13.unicum.ui.components.pageSwipe
import io.github.peol13.unicum.ui.components.rememberHaptics
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumTrack
import io.github.peol13.unicum.ui.theme.UnicumType
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/**
 * Calendario del Diario: in alto cosa colora i giorni (calorie, sonno, prontezza), poi il mese con le frecce (o lo swipe)
 * e la griglia. Il puntino sotto il numero = allenamento. Toccando un giorno passato o oggi lo si sceglie.
 * [days] = null finché il mese non è caricato (caselle senza colore).
 */
@Composable
internal fun DiaryCalendar(
    month: YearMonth,
    onMonth: (YearMonth) -> Unit,
    mode: DiaryColorMode,
    onMode: (DiaryColorMode) -> Unit,
    days: List<DiaryDay>?,
    selected: LocalDate,
    onSelect: (LocalDate) -> Unit
) {
    val haptics = rememberHaptics()
    val current = YearMonth.from(DateUtils.today())
    val byDate = days?.associateBy { it.date }.orEmpty()

    // "Ciclo" solo se il ciclo è acceso
    val cycleOn = io.github.peol13.unicum.data.CycleStore.enabled
    val modes = DiaryColorMode.entries.filter { it != DiaryColorMode.CICLO || cycleOn }
    val labels = mapOf(
        DiaryColorMode.CALORIE to tr("Calorie"), DiaryColorMode.SONNO to tr("Sonno"),
        DiaryColorMode.PRONTEZZA to tr("Prontezza"), DiaryColorMode.CICLO to tr("Ciclo")
    )
    UnicumSegmented(
        options = modes.map { labels.getValue(it) },
        selected = modes.indexOf(mode).takeIf { it >= 0 },
        onSelect = { onMode(modes[it]) }
    )
    // Ciclo: solo i giorni fino a oggi, con le fasi stimate dai cicli segnati (le previsioni stanno nella pagina del ciclo)
    val cycleData = io.github.peol13.unicum.data.CycleStore.data
    val cycleForecast = if (mode == DiaryColorMode.CICLO) androidx.compose.runtime.remember(cycleData) {
        io.github.peol13.unicum.data.CycleEngine.forecast(cycleData, DateUtils.today())
    } else null
    Spacer(Modifier.height(4.dp))
    // Swipe sul mese = mese prima o dopo, come le frecce (niente mesi futuri)
    Column(
        Modifier.fillMaxWidth().pageSwipe { dir ->
            val target = month.plusMonths(dir.toLong())
            (target <= current).also { if (it) onMonth(target) }
        }
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { haptics.tick(); onMonth(month.minusMonths(1)) }) {
                Icon(Icons.Rounded.ChevronLeft, tr("Mese precedente"), tint = UnicumPrimary, modifier = Modifier.size(30.dp))
            }
            Text(
                monthLabel(month), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
            )
            val canNext = month < current
            IconButton(onClick = { haptics.tick(); onMonth(month.plusMonths(1)) }, enabled = canNext) {
                Icon(
                    Icons.Rounded.ChevronRight, tr("Mese successivo"),
                    tint = if (canNext) UnicumPrimary else UnicumDark.copy(alpha = .25f), modifier = Modifier.size(30.dp)
                )
            }
        }

        UnicumCard(padding = 12.dp) {
            val cells = DiaryMonth.grid(month)
            // Iniziali da lunedì a domenica (la prima settimana piena qualunque va bene)
            val monday = DateUtils.weekStart(month.atDay(1))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                DateUtils.weekDays(monday).forEach {
                    Text(
                        DateUtils.weekdayInitial(it), color = UnicumDark.copy(alpha = .5f), style = UnicumType.Caption,
                        textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            val goal = UserSettings.targetDeficitKcal
            cells.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth().padding(bottom = 5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    week.forEach { date ->
                        Box(Modifier.weight(1f).aspectRatio(1f)) {
                            if (date != null) {
                                val day = byDate[date]
                                val cycleFill = cycleForecast?.takeIf { !date.isAfter(DateUtils.today()) }?.let { f ->
                                    val info = io.github.peol13.unicum.data.CycleEngine.day(date, cycleData, f.periods, f.stats, DateUtils.today())
                                    cycleDayColor(info)?.let { c ->
                                        c.copy(alpha = c.alpha * when {
                                            info.isPeriod -> .75f
                                            info.isOvulation -> .6f
                                            else -> .3f
                                        })
                                    }
                                }
                                DayCell(
                                    date = date,
                                    level = day?.let { DiaryMonth.level(it, mode, goal) } ?: DiaryLevel.NONE,
                                    fillOverride = cycleFill,
                                    trained = day?.trained == true,
                                    isToday = date == DateUtils.today(),
                                    isFuture = date.isAfter(DateUtils.today()),
                                    isSelected = date == selected,
                                    onClick = { haptics.tick(); onSelect(date) }
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            if (mode == DiaryColorMode.CICLO) CycleLegend(cycleData.settings.method.hormonal) else Legend(mode)
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    level: DiaryLevel,
    fillOverride: Color? = null,
    trained: Boolean,
    isToday: Boolean,
    isFuture: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(10.dp)
    val fill = fillOverride ?: levelColor(level)
    val textColor = when {
        isFuture -> UnicumDark.copy(alpha = .25f)
        level == DiaryLevel.NONE && fillOverride == null -> UnicumDark.copy(alpha = .55f)
        else -> UnicumDark
    }
    val description = buildString {
        append(DateUtils.fullLabel(date))
        if (trained) append(", " + tr("allenamento"))
    }
    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(if (isFuture) Color.Transparent else fill ?: UnicumTrack.copy(alpha = .55f))
            .then(if (isSelected) Modifier.border(2.dp, UnicumPrimary, shape) else Modifier)
            .then(if (isFuture) Modifier else Modifier.clickable(onClick = onClick))
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Text(
            date.dayOfMonth.toString(), color = textColor, style = UnicumType.Detail,
            fontWeight = if (isToday || isSelected) FontWeight.SemiBold else FontWeight.Normal
        )
        if (trained) {
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp)
                    .size(4.dp).clip(CircleShape).background(textColor)
            )
        }
    }
}

/** Colori della linea del deficit, tenui: buono / a metà / basso. null = nessun dato. */
@Composable
private fun levelColor(level: DiaryLevel): Color? = when (level) {
    DiaryLevel.GOOD -> DeficitGreen.copy(alpha = .55f)
    DiaryLevel.MID -> DeficitYellow.copy(alpha = .55f)
    DiaryLevel.LOW -> DeficitRed.copy(alpha = .45f)
    DiaryLevel.NONE -> null
}

@Composable
private fun Legend(mode: DiaryColorMode) {
    val labels = when (mode) {
        DiaryColorMode.CALORIE ->
            if (io.github.peol13.unicum.data.UserSettings.targetDeficitKcal < 0) listOf(tr("obiettivo"), tr("surplus"), tr("deficit"))
            else listOf(tr("obiettivo"), tr("deficit"), tr("surplus"))
        DiaryColorMode.SONNO -> listOf(tr("7 h o più"), tr("6–7 h"), tr("meno di 6 h"))
        DiaryColorMode.PRONTEZZA -> listOf(tr("70 o più"), tr("50–69"), tr("sotto 50"))
        DiaryColorMode.CICLO -> return
    }
    val levels = listOf(DiaryLevel.GOOD, DiaryLevel.MID, DiaryLevel.LOW)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        levels.zip(labels).forEach { (level, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(levelColor(level)!!))
                Spacer(Modifier.width(4.dp))
                Text(label, color = UnicumDark.copy(alpha = .6f), style = UnicumType.Note)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(4.dp).clip(CircleShape).background(UnicumDark.copy(alpha = .6f)))
            Spacer(Modifier.width(4.dp))
            Text(tr("allenamento"), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Note)
        }
    }
}

@Composable
private fun CycleLegend(hormonal: Boolean) {
    val period = io.github.peol13.unicum.ui.theme.CyclePeriodColor
    val items = buildList {
        add(period.copy(alpha = .75f) to if (hormonal) tr("sanguinamento") else tr("mestruazioni"))
        if (!hormonal) {
            add(io.github.peol13.unicum.ui.theme.CycleFertileColor.copy(alpha = .3f) to tr("finestra fertile"))
            add(io.github.peol13.unicum.ui.theme.CycleOvulationColor.copy(alpha = .6f) to tr("ovulazione"))
            add(io.github.peol13.unicum.ui.theme.CycleLutealColor.copy(alpha = .3f) to tr("luteale"))
        }
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { (color, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
                Spacer(Modifier.width(4.dp))
                Text(label, color = UnicumDark.copy(alpha = .6f), style = UnicumType.Note)
            }
        }
    }
    Text(tr("Fasi stimate dai giorni che segni; le previsioni sono nella pagina del ciclo."), color = UnicumDark.copy(alpha = .45f), style = UnicumType.Note, lineHeight = 15.sp)
}

/** "Dicembre 2026", nella lingua dell'app. */
private fun monthLabel(month: YearMonth): String =
    month.format(DateTimeFormatter.ofPattern("LLLL yyyy", I18n.locale)).replaceFirstChar { it.uppercase(I18n.locale) }
