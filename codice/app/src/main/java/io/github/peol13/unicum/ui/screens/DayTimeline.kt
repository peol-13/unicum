package io.github.peol13.unicum.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.peol13.unicum.UnicumAppState
import io.github.peol13.unicum.data.Activity
import io.github.peol13.unicum.data.DateUtils
import io.github.peol13.unicum.data.Drink
import io.github.peol13.unicum.data.DrinkKinds
import io.github.peol13.unicum.data.FoodNames
import io.github.peol13.unicum.data.Meal
import io.github.peol13.unicum.data.MealTime
import io.github.peol13.unicum.data.MetricType
import io.github.peol13.unicum.data.Nap
import io.github.peol13.unicum.data.SleepNight
import io.github.peol13.unicum.data.UnicumRepository
import io.github.peol13.unicum.i18n.I18n
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.ui.Route
import io.github.peol13.unicum.ui.components.AddEntryState
import io.github.peol13.unicum.ui.components.DeleteRed
import io.github.peol13.unicum.ui.components.UnicumCard
import io.github.peol13.unicum.ui.components.UnicumChip
import io.github.peol13.unicum.ui.sections.MealSection
import io.github.peol13.unicum.ui.sections.activityIcon
import io.github.peol13.unicum.ui.sections.fmt
import io.github.peol13.unicum.ui.sections.formatClock
import io.github.peol13.unicum.ui.sections.formatDuration
import io.github.peol13.unicum.ui.sections.rememberDayStats
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumSecondary
import io.github.peol13.unicum.ui.theme.UnicumTrack
import io.github.peol13.unicum.ui.theme.UnicumType
import io.github.peol13.unicum.ui.theme.LocalUnicumColors

/** Una voce della linea del giorno, con il minuto del giorno per l'ordine (-1 = prima di tutto). */
private sealed class Entry(val minute: Int) {
    class Bed(val night: SleepNight) : Entry(-1)
    class Wake(val night: SleepNight) : Entry(MealTime.fromMillis(night.endMillis))
    class NapItem(val nap: Nap) : Entry(MealTime.fromMillis(nap.startMillis))
    /** Un pasto (colazione, pranzo, cena o un "Altro" col suo nome); vuoto = pasto principale non ancora registrato. */
    class MealGroup(val type: String, val meals: List<Meal>, minute: Int) : Entry(minute)
    class DrinkItem(val drink: Drink) : Entry(MealTime.fromMillis(drink.takenAt))
    class Workout(val activity: Activity) : Entry(activity.startMinute ?: (24 * 60 - 1))
    class Now(minute: Int) : Entry(minute)
}

/**
 * La linea del giorno scelto nel calendario: notte, pasti, bevande e allenamenti in ordine di orario.
 * I pasti si aprono toccandoli (alimenti, modifica, "Aggiungi", "Prendi dal piano"); quelli principali
 * mancanti compaiono tratteggiati. Per oggi, all'orario attuale, si aggiunge qualcosa.
 */
@Composable
internal fun DayTimeline(onNavigate: (Route) -> Unit, adding: AddEntryState, onAddDrink: () -> Unit) {
    val context = LocalContext.current
    val date = UnicumAppState.selectedDate
    val day = DateUtils.parse(date)
    val data = UnicumAppState.dayData
    val stats = rememberDayStats()

    Text(
        if (UnicumAppState.isToday || day == DateUtils.today().minusDays(1)) "${DateUtils.relativeLabel(day)} · ${DateUtils.fullLabel(day)}"
        else DateUtils.fullLabel(day),
        color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold
    )
    Spacer(Modifier.height(10.dp))

    // Ciclo del giorno (fase, giorno del ciclo, flusso): apre la pagina del ciclo
    CycleDiaryLine(day) { onNavigate(Route.Detail(DetailTopic.CICLO)) }

    // Tre numeri del giorno: le calorie e i passi aprono le pagine di dettaglio (macro, vitamine, attività)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SummaryTile(tr("mangiato"), "${fmt(stats.eaten)} kcal", Modifier.weight(1f)) { onNavigate(Route.Detail(DetailTopic.CALORIE)) }
        val surplus = data.meals.isNotEmpty() && stats.deficit < 0
        SummaryTile(
            if (surplus) tr("surplus") else tr("deficit"),
            if (data.meals.isEmpty()) "–" else "${fmt(kotlin.math.abs(stats.deficit))} kcal",
            Modifier.weight(1f)
        ) { onNavigate(Route.Detail(DetailTopic.CALORIE)) }
        SummaryTile(tr("passi"), UnicumAppState.steps?.let { fmt(it) } ?: "–", Modifier.weight(1f)) {
            onNavigate(Route.Detail(DetailTopic.ATTIVITA))
        }
    }
    Spacer(Modifier.height(16.dp))

    val night = UnicumAppState.health.sleep.firstOrNull { it.date == date }
    val drinks = UnicumAppState.drinkDay.takeIf { it.date == date }?.drinks.orEmpty()
    val groups = MealTime.groups(data.meals, withEmptyOther = false)
    val isFuture = day.isAfter(DateUtils.today())
    val entries = buildList {
        if (night != null) {
            add(Entry.Bed(night))
            // Il risveglio solo se è davvero in questo giorno (una notte finita dopo la mezzanotte)
            if (DateUtils.parse(date) == java.time.Instant.ofEpochMilli(night.endMillis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()) {
                add(Entry.Wake(night))
            }
            night.naps.forEach { add(Entry.NapItem(it)) }
        }
        groups.forEach { (type, meals) ->
            add(Entry.MealGroup(type, meals, meals.mapNotNull { it.minuteOfDay }.minOrNull() ?: MealTime.typical(type)))
        }
        if (!isFuture) {
            MealTime.TYPES.take(3).filter { main -> groups.none { it.first.equals(main, true) } }
                .forEach { add(Entry.MealGroup(it, emptyList(), MealTime.typical(it))) }
        }
        drinks.forEach { add(Entry.DrinkItem(it)) }
        data.activities.forEach { add(Entry.Workout(it)) }
        if (UnicumAppState.isToday) add(Entry.Now(MealTime.now()))
    }.sortedBy { it.minute }

    val detailIds by produceState(emptySet<String>(), data) { value = UnicumRepository.workoutDetailIds(context) }
    var open by remember(date) { mutableStateOf<String?>(null) }

    entries.forEachIndexed { i, entry ->
        val first = i == 0
        val last = i == entries.lastIndex
        when (entry) {
            is Entry.Bed -> TimelineRow(formatClock(entry.night.startMillis), sleepColor(), first, last) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onNavigate(Route.Detail(DetailTopic.SONNO)) }) {
                    Text("${tr("Sonno")} · ${formatDuration(entry.night.durationMinutes)}", color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.SemiBold)
                    val parts = buildList {
                        UnicumAppState.health.metric(MetricType.HRV_NIGHT, date)?.let { add("HRV ${it.toInt()}") }
                        val restorative = entry.night.deepMinutes + entry.night.remMinutes
                        if (restorative > 0) add(tr("profondo e REM %s", formatDuration(restorative)))
                    }
                    if (parts.isNotEmpty()) Text(parts.joinToString(" · "), color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption)
                }
            }
            is Entry.Wake -> TimelineRow(MealTime.format(entry.minute), sleepColor(), first, last) {
                Text(tr("sveglia"), color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption)
            }
            is Entry.NapItem -> TimelineRow(MealTime.format(entry.minute), sleepColor(), first, last) {
                Text(
                    "${tr("Pisolino")} · ${formatDuration(entry.nap.minutes)}",
                    color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { onNavigate(Route.Detail(DetailTopic.SONNO)) }
                )
            }
            is Entry.MealGroup -> {
                val ghost = entry.meals.isEmpty()
                TimelineRow(MealTime.format(entry.minute), UnicumSecondary, first, last, hollow = ghost) {
                    if (open == entry.type) {
                        MealSection(
                            title = entry.type,
                            meals = entry.meals,
                            onAdd = { adding.addMeal(entry.type) },
                            onDelete = { UnicumAppState.removeMeal(context, it) }
                        )
                        Text(
                            tr("Riduci"), color = UnicumPrimary, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { open = null }.padding(8.dp)
                        )
                    } else {
                        MealSummary(entry.type, entry.meals) { open = entry.type }
                    }
                }
            }
            is Entry.DrinkItem -> TimelineRow(MealTime.format(entry.minute), drinkColor(), first, last) {
                DrinkRow(entry.drink) { UnicumAppState.removeDrink(context, entry.drink) }
            }
            is Entry.Workout -> {
                val a = entry.activity
                TimelineRow(a.startMinute?.let { MealTime.format(it) } ?: "", UnicumPrimary, first, last) {
                    val externalId = a.externalId
                    WorkoutSummary(
                        a,
                        onClick = if (externalId != null && externalId in detailIds) ({ onNavigate(Route.Workout(externalId)) }) else null,
                        onDelete = if (a.isManual) ({ UnicumAppState.removeActivity(context, a) }) else null
                    )
                }
            }
            is Entry.Now -> TimelineRow(tr("ora"), UnicumPrimary, first, last, hollow = true) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    UnicumChip("+ " + tr("Pasto"), selected = false, onClick = { adding.addMeal() }, compact = true)
                    UnicumChip("+ " + tr("Bevanda"), selected = false, onClick = onAddDrink, compact = true)
                    UnicumChip("+ " + tr("Allenamento"), selected = false, onClick = { adding.addActivity() }, compact = true)
                }
            }
        }
    }
}

/**
 * Una riga della linea: orario a sinistra, linea verticale col pallino, contenuto a destra. La linea si disegna
 * sullo sfondo della riga (niente misure intrinseche: dentro ci sono card con dialog). [hollow] = pallino vuoto.
 */
@Composable
private fun TimelineRow(
    time: String,
    dot: Color,
    first: Boolean,
    last: Boolean,
    hollow: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val track = UnicumTrack
    val background = io.github.peol13.unicum.ui.theme.UnicumBackground
    Row(
        Modifier.fillMaxWidth().drawBehind {
            val x = 56.dp.toPx()
            val dotY = 11.dp.toPx()
            val stroke = 2.dp.toPx()
            drawLine(
                track, Offset(x, if (first) dotY else 0f), Offset(x, if (last) dotY else size.height), stroke,
                pathEffect = if (last && hollow) PathEffect.dashPathEffect(floatArrayOf(6f, 6f)) else null
            )
            drawCircle(dot, radius = 6.dp.toPx(), center = Offset(x, dotY))
            if (hollow) drawCircle(background, radius = 4.dp.toPx(), center = Offset(x, dotY))
        }
    ) {
        Text(
            time, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption, textAlign = TextAlign.End,
            maxLines = 1, modifier = Modifier.width(44.dp).padding(top = 1.dp)
        )
        Spacer(Modifier.width(28.dp))
        Column(Modifier.weight(1f).padding(bottom = 14.dp), content = content)
    }
}

@Composable
private fun SummaryTile(label: String, value: String, modifier: Modifier, onClick: () -> Unit) {
    UnicumCard(modifier = modifier, onClick = onClick, padding = 10.dp) {
        Text(label, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Note, maxLines = 1)
        Text(value, color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Pasto chiuso: nome, kcal e alimenti; tratteggiato se è un pasto principale non ancora registrato. */
@Composable
private fun MealSummary(type: String, meals: List<Meal>, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    if (meals.isEmpty()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
                .border(1.dp, UnicumAccent.copy(alpha = .8f), shape).clickable(onClick = onOpen)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(MealTime.label(type), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.SemiBold)
                Text(tr("da registrare"), color = UnicumDark.copy(alpha = .5f), style = UnicumType.Caption)
            }
            Icon(Icons.Rounded.Add, tr("Aggiungi"), tint = UnicumPrimary, modifier = Modifier.size(20.dp))
        }
    } else {
        UnicumCard(onClick = onOpen, padding = 12.dp) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(MealTime.label(type), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("${fmt(meals.sumOf { it.calories })} kcal", color = UnicumPrimary, style = UnicumType.Body, fontWeight = FontWeight.SemiBold)
            }
            Text(
                meals.joinToString(", ") { FoodNames.label(it.name) }, color = UnicumDark.copy(alpha = .55f),
                style = UnicumType.Caption, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DrinkRow(drink: Drink, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (DrinkKinds.isWater(drink.kind)) Icons.Rounded.WaterDrop else Icons.Rounded.LocalCafe, null,
            tint = drinkColor(), modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text("${drink.label} · ${drink.ml} ml", color = UnicumDark.copy(alpha = .7f), style = UnicumType.Caption, modifier = Modifier.weight(1f))
        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Rounded.Close, tr("Elimina"), tint = DeleteRed.copy(alpha = .7f), modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun WorkoutSummary(a: Activity, onClick: (() -> Unit)?, onDelete: (() -> Unit)?) {
    UnicumCard(onClick = onClick, padding = 12.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(activityIcon(a.type), null, tint = UnicumPrimary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(tr(a.type), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.SemiBold)
                val parts = buildList {
                    add(formatDuration(a.durationMinutes))
                    a.distanceMeters?.takeIf { it > 0 }?.let { add("%.1f km".format(I18n.locale, it / 1000.0)) }
                    if (a.calories > 0) add("${fmt(a.calories)} kcal")
                }
                Text(parts.joinToString(" · "), color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption)
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.Close, tr("Elimina"), tint = DeleteRed, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** Lilla tenue per la notte (come i toni della palette dei tipi di seduta). */
@Composable
private fun sleepColor(): Color = if (LocalUnicumColors.current.isDark) Color(0xFFAA9BC4) else Color(0xFF8E7DB0)

/** Sabbia per acqua e caffè. */
@Composable
private fun drinkColor(): Color = if (LocalUnicumColors.current.isDark) Color(0xFFDDB07E) else Color(0xFFC9A66B)
