package io.github.peol13.unicum.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.peol13.unicum.UnicumAppState
import io.github.peol13.unicum.data.Caffeine
import io.github.peol13.unicum.data.CaffeineDose
import io.github.peol13.unicum.data.DateUtils
import io.github.peol13.unicum.data.Drink
import io.github.peol13.unicum.data.DrinkData
import io.github.peol13.unicum.data.DrinkHistoryDay
import io.github.peol13.unicum.data.DrinkInsight
import io.github.peol13.unicum.data.DrinkKinds
import io.github.peol13.unicum.data.MealTime
import io.github.peol13.unicum.data.UserSettings
import io.github.peol13.unicum.i18n.lfmt
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.ui.components.CardHeader
import io.github.peol13.unicum.ui.components.MealTimePill
import io.github.peol13.unicum.ui.components.ThinProgress
import io.github.peol13.unicum.ui.components.UnicumButton
import io.github.peol13.unicum.ui.components.UnicumCard
import io.github.peol13.unicum.ui.components.UnicumChip
import io.github.peol13.unicum.ui.components.UnicumDialog
import io.github.peol13.unicum.ui.components.UnicumSegmented
import io.github.peol13.unicum.ui.components.rememberHaptics
import io.github.peol13.unicum.ui.components.unicumFieldColors
import io.github.peol13.unicum.ui.components.unicumFieldTextStyle
import io.github.peol13.unicum.ui.sections.Gap
import io.github.peol13.unicum.ui.theme.CaffeineAlertColor
import io.github.peol13.unicum.ui.theme.CaffeineColor
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumSecondary
import io.github.peol13.unicum.ui.theme.UnicumSurface
import io.github.peol13.unicum.ui.theme.UnicumType
import java.time.LocalDate
import kotlin.math.roundToInt

// ------------------------------------------------------------------
// Testi
// ------------------------------------------------------------------

/** "750 ml", "1,2 L", "2 L". */
internal fun waterText(ml: Int): String = when {
    ml < 1000 -> "$ml ml"
    ml % 1000 == 0 -> "${ml / 1000} L"
    else -> lfmt("%.1f L", ml / 1000.0)
}

private fun clock(millis: Long): String = MealTime.format(Caffeine.minuteOfDay(millis))

// ------------------------------------------------------------------
// Card della Home
// ------------------------------------------------------------------

/** Card della Home: acqua e caffeina del giorno con i pulsanti rapidi, e quanta caffeina resterà a letto. */
@Composable
fun DrinksHomeCard(onDetails: () -> Unit) {
    val day = UnicumAppState.drinkDay
    var addingCaffeine by remember { mutableStateOf(false) }
    if (addingCaffeine) AddDrinkDialog(caffeineOnly = true, onDismiss = { addingCaffeine = false })

    UnicumCard(onClick = onDetails) {
        CardHeader(Icons.Rounded.WaterDrop, tr("Acqua e caffeina"), action = tr("Dettagli"), onAction = onDetails)
        Spacer(Modifier.height(14.dp))
        WaterBlock(day.waterMl, waterGoal())
        Spacer(Modifier.height(16.dp))
        CaffeineTotalBlock(day.caffeineMg)
        Spacer(Modifier.height(8.dp))
        QuickCaffeineChips(day.quickCaffeine, onMore = { addingCaffeine = true })
        if (day.allDoses.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            SleepLine(day.allDoses, day.bedtime)
        }
    }
}

/** Obiettivo dell'acqua del giorno mostrato (a mano o stimato con gli allenamenti del giorno). */
@Composable
private fun waterGoal(): Int = UserSettings.waterGoalMl(UnicumAppState.dayData.activities.sumOf { it.calories })

@Composable
private fun WaterBlock(waterMl: Int, goalMl: Int, withChips: Boolean = true) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    var addingWater by remember { mutableStateOf(false) }
    if (addingWater) AddWaterDialog(onDismiss = { addingWater = false })
    AmountRow(waterText(waterMl), "/ " + waterText(goalMl), tr("acqua"))
    Spacer(Modifier.height(6.dp))
    ThinProgress(waterMl / goalMl.coerceAtLeast(1).toFloat(), color = UnicumSecondary, height = 8.dp)
    if (withChips) {
        Spacer(Modifier.height(8.dp))
        // Margini stretti: i tre recipienti e "Altro…" stanno su una riga (con testi lunghi si va a capo)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                DrinkKinds.WATER_GLASS to tr("+ bicchiere"),
                DrinkKinds.WATER_BOTTLE to tr("+ bottiglietta"),
                DrinkKinds.WATER_FLASK to tr("+ borraccia")
            ).forEach { (k, label) ->
                UnicumChip(label, selected = false, compact = true, sidePadding = 8.dp, onClick = {
                    haptics.tick()
                    UnicumAppState.addDrink(context, k.key, k.ml, 0f, withUndo = false)
                })
            }
            UnicumChip(tr("Altro…"), selected = false, compact = true, sidePadding = 8.dp, onClick = { addingWater = true })
        }
    }
}

@Composable
private fun CaffeineTotalBlock(mg: Int) {
    val over = mg > Caffeine.DAILY_LIMIT_MG
    AmountRow("$mg mg", "/ ${Caffeine.DAILY_LIMIT_MG} mg", tr("caffeina"))
    Spacer(Modifier.height(6.dp))
    ThinProgress(mg / Caffeine.DAILY_LIMIT_MG.toFloat(), color = if (over) CaffeineAlertColor else CaffeineColor, height = 8.dp)
}

@Composable
private fun QuickCaffeineChips(kinds: List<DrinkKinds.Kind>, onMore: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        kinds.forEach { quick ->
            // La versione con le quantità di adesso (possono essere appena cambiate)
            val k = DrinkKinds.byKey(quick.key) ?: quick
            UnicumChip("+ " + k.label.lowercase(io.github.peol13.unicum.i18n.I18n.locale), selected = false, compact = true, onClick = {
                haptics.tick()
                UnicumAppState.addDrink(context, k.key, k.ml, k.caffeineMg.toFloat(), withUndo = false)
            })
        }
        UnicumChip(tr("Altro…"), selected = false, compact = true, onClick = onMore)
    }
}

/** Numero grande, obiettivo e, a destra, di che cosa si parla. */
@Composable
private fun AmountRow(value: String, goal: String, what: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(value, color = UnicumDark, style = UnicumType.Section, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(6.dp))
        Text(goal, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Detail, modifier = Modifier.padding(bottom = 3.dp).weight(1f))
        Text(what, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption, modifier = Modifier.padding(bottom = 3.dp))
    }
}

/** "A letto (23:15) circa 45 mg: sotto la soglia del sonno", colorata se si va oltre. */
@Composable
private fun SleepLine(doses: List<CaffeineDose>, bedtime: Long) {
    val atBed = Caffeine.atSleep(doses, bedtime).roundToInt()
    val over = atBed > Caffeine.SLEEP_THRESHOLD_MG
    val color = if (over) CaffeineAlertColor else UnicumDark.copy(alpha = .65f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Bedtime, null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            if (over) tr("A letto (%s) circa %d mg: sopra la soglia del sonno", clock(bedtime), atBed)
            else tr("A letto (%s) circa %d mg: sotto la soglia del sonno", clock(bedtime), atBed),
            color = color, style = UnicumType.Caption, fontWeight = if (over) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

// ------------------------------------------------------------------
// Pagina di dettaglio
// ------------------------------------------------------------------

/** Contenuto della pagina "Acqua e caffeina": curva della caffeina, acqua, bevande, storico e incroci. */
@Composable
fun DrinksDetail() {
    val day = UnicumAppState.drinkDay
    CaffeineCurveCard(day.allDoses, day.todayDoses, day.caffeineMg, day.bedtime, day.date, UnicumAppState.health.sleep.isNotEmpty())
    Gap()
    WaterDetailCard(day.waterMl, day.mealWaterMl)
    Gap()
    DrinkListCard(day.drinks, UnicumAppState.dayData.meals.filter { io.github.peol13.unicum.data.MealDrinks.counts(it.name) })
    Gap()
    DrinkHistoryCard()
    Gap()
    DrinkInsightsCard()
}

@Composable
private fun CaffeineCurveCard(
    doses: List<CaffeineDose>,
    todayDoses: List<CaffeineDose>,
    totalMg: Int,
    bedtime: Long,
    date: String,
    hasNights: Boolean
) {
    val isToday = UnicumAppState.isToday
    val now = System.currentTimeMillis()
    val dayStart = MealTime.toMillis(date.ifEmpty { LocalDate.now().toString() }, 0)
    // Dalle 6 (o dalla prima caffeina, se prima) a due ore dopo l'ora di dormire
    val from = minOf(dayStart + 6 * 3_600_000L, (todayDoses.minOfOrNull { it.atMillis } ?: Long.MAX_VALUE) - 30 * 60_000L)
    val to = bedtime + 2 * 3_600_000L
    val atBed = Caffeine.atSleep(doses, bedtime).roundToInt()
    val over = atBed > Caffeine.SLEEP_THRESHOLD_MG

    var editingSizes by remember { mutableStateOf(false) }
    if (editingSizes) DrinkSizesDialog(water = false, onDismiss = { editingSizes = false })

    UnicumCard {
        CardHeader(Icons.Rounded.Coffee, tr("Caffeina in corpo"))
        Spacer(Modifier.height(12.dp))
        if (isToday) {
            AmountRow("${Caffeine.level(doses, now).roundToInt()} mg", "", tr("adesso"))
            Spacer(Modifier.height(2.dp))
        }
        Text(
            if (over) tr("Alle %s circa %d mg: sopra la soglia del sonno (%d mg). Potrebbe accorciare il sonno profondo.", clock(bedtime), atBed, Caffeine.SLEEP_THRESHOLD_MG)
            else tr("Alle %s circa %d mg: sotto la soglia del sonno (%d mg).", clock(bedtime), atBed, Caffeine.SLEEP_THRESHOLD_MG),
            color = if (over) CaffeineAlertColor else UnicumDark.copy(alpha = .7f),
            style = UnicumType.Detail, fontWeight = if (over) FontWeight.SemiBold else FontWeight.Normal
        )
        Spacer(Modifier.height(12.dp))
        CaffeineChart(doses, todayDoses, from, to, bedtime, if (isToday) now else null)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            LegendDash(CaffeineAlertColor)
            Text(tr("soglia del sonno"), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Note)
            Spacer(Modifier.width(14.dp))
            LegendDash(UnicumPrimary)
            Text(tr("a letto"), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Note)
        }
        Spacer(Modifier.height(14.dp))
        CaffeineTotalBlock(totalMg)
        Spacer(Modifier.height(10.dp))
        val advice = when {
            totalMg > Caffeine.DAILY_LIMIT_MG -> tr("Hai superato i %d mg consigliati in un giorno.", Caffeine.DAILY_LIMIT_MG)
            !isToday -> null
            else -> {
                val espresso = DrinkKinds.ESPRESSO.caffeineMg.toDouble()
                val last = Caffeine.lastOkTime(doses, bedtime, espresso, now)
                if (last == null) tr("Per stare sotto la soglia del sonno, oggi meglio niente altra caffeina.")
                else tr("Un altro espresso va ancora bene fino alle %s.", clock(last))
            }
        }
        if (advice != null) Text(advice, color = UnicumDark, style = UnicumType.Detail, fontWeight = FontWeight.Medium)
        TextButton(onClick = { editingSizes = true }) {
            Text(tr("Modifica le quantità"), color = UnicumPrimary, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            tr("Stima: la caffeina sale in circa un'ora e si dimezza in circa %d ore, ma da persona a persona va da 3 a 7.", Caffeine.HALF_LIFE_H.toInt()) + " " +
                (if (hasNights) tr("L'ora di dormire è la media delle tue ultime notti.") else tr("Ora di dormire: 23:00, finché non ci sono notti registrate.")),
            color = UnicumDark.copy(alpha = .5f), style = UnicumType.Note
        )
    }
}

@Composable
private fun LegendDash(color: Color) {
    Canvas(Modifier.width(18.dp).height(8.dp)) {
        drawLine(
            color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
        )
    }
    Spacer(Modifier.width(6.dp))
}

/**
 * La curva della caffeina nel corpo: sale dopo ogni bevanda e scende piano. Linea tratteggiata della soglia del sonno,
 * linea dell'ora di dormire e, oggi, dell'ora attuale. Toccando o trascinando si legge il valore a quell'ora.
 */
@Composable
private fun CaffeineChart(
    doses: List<CaffeineDose>,
    todayDoses: List<CaffeineDose>,
    from: Long,
    to: Long,
    bedtime: Long,
    now: Long?
) {
    val points = remember(doses, from, to) { Caffeine.curve(doses, from, to, stepMin = 5) }
    val peak = points.maxOfOrNull { it.second } ?: 0.0
    val yMax = maxOf(peak * 1.2, Caffeine.SLEEP_THRESHOLD_MG * 2.4, 100.0)
    var selected by remember(points) { mutableStateOf<Long?>(null) }
    val measurer = rememberTextMeasurer()
    val color = CaffeineColor
    val alert = CaffeineAlertColor
    val bedColor = UnicumPrimary
    val grid = UnicumDark.copy(alpha = .08f)
    val labelColor = UnicumDark.copy(alpha = .45f)
    val cursor = UnicumDark.copy(alpha = .45f)
    val surface = UnicumSurface
    val labelStyle = TextStyle(color = labelColor, fontSize = 10.sp)
    val span = (to - from).coerceAtLeast(1L)

    Column {
        val sel = selected
        Text(
            if (sel != null) "${clock(sel)} · ${Caffeine.level(doses, sel).roundToInt()} mg"
            else tr("Tocca il grafico per leggere un orario"),
            color = if (sel != null) color else UnicumDark.copy(alpha = .5f),
            style = UnicumType.Caption, fontWeight = if (sel != null) FontWeight.SemiBold else FontWeight.Normal
        )
        Spacer(Modifier.height(6.dp))
        val pick by rememberUpdatedState { px: Float, width: Float -> selected = from + ((px / width).coerceIn(0f, 1f) * span).toLong() }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(190.dp)
                .pointerInput(points) { detectTapGestures { pick(it.x, size.width.toFloat()) } }
                .pointerInput(points) {
                    detectHorizontalDragGestures(onDragEnd = {}) { change, _ ->
                        change.consume()
                        pick(change.position.x, size.width.toFloat())
                    }
                }
        ) {
            val left = 30.dp.toPx()
            val bottom = 18.dp.toPx()
            val w = size.width - left
            val h = size.height - bottom
            fun px(t: Long) = left + (t - from).toFloat() / span * w
            fun py(mg: Double) = (h - (mg / yMax).toFloat().coerceIn(0f, 1f) * h)

            // Griglia ogni 50 o 100 mg, con le etichette a sinistra
            val step = if (yMax > 250) 100 else 50
            var g = 0
            while (g <= yMax) {
                val y = py(g.toDouble())
                drawLine(grid, Offset(left, y), Offset(size.width, y), 1.dp.toPx())
                val text = measurer.measure("$g", labelStyle)
                drawText(text, topLeft = Offset(left - text.size.width - 4.dp.toPx(), y - text.size.height / 2f))
                g += step
            }
            // Ore sotto l'asse, ogni 3 ore
            val zone = java.time.ZoneId.systemDefault()
            var hour = java.time.Instant.ofEpochMilli(from).atZone(zone).withMinute(0).withSecond(0).withNano(0).plusHours(1)
            while (hour.toInstant().toEpochMilli() < to) {
                if (hour.hour % 3 == 0) {
                    val x = px(hour.toInstant().toEpochMilli())
                    val text = measurer.measure("%02d".format(java.util.Locale.ROOT, hour.hour), labelStyle)
                    drawText(text, topLeft = Offset(x - text.size.width / 2f, h + 3.dp.toPx()))
                }
                hour = hour.plusHours(1)
            }

            // Area e curva
            val line = Path()
            val fill = Path()
            points.forEachIndexed { i, (t, mg) ->
                val p = Offset(px(t), py(mg))
                if (i == 0) { line.moveTo(p.x, p.y); fill.moveTo(p.x, h); fill.lineTo(p.x, p.y) } else { line.lineTo(p.x, p.y); fill.lineTo(p.x, p.y) }
            }
            fill.lineTo(px(points.last().first), h)
            fill.close()
            // Oggi la parte dopo "adesso" è una previsione: più chiara
            val stroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val split = if (now != null && now in from..to) px(now) else null
            if (split == null) {
                drawPath(fill, color.copy(alpha = .16f))
                drawPath(line, color, style = stroke)
            } else {
                drawPath(fill, color.copy(alpha = .08f))
                drawPath(line, color.copy(alpha = .45f), style = stroke)
                clipRect(right = split) {
                    drawPath(fill, color.copy(alpha = .10f))
                    drawPath(line, color, style = stroke)
                }
            }

            // Soglia del sonno
            val ty = py(Caffeine.SLEEP_THRESHOLD_MG.toDouble())
            drawLine(alert, Offset(left, ty), Offset(size.width, ty), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))

            // Ora di dormire
            val bx = px(bedtime)
            drawLine(bedColor, Offset(bx, 0f), Offset(bx, h), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
            val bedLabel = measurer.measure(clock(bedtime), labelStyle.copy(color = bedColor, fontWeight = FontWeight.SemiBold))
            drawText(bedLabel, topLeft = Offset((bx - bedLabel.size.width - 3.dp.toPx()).coerceAtLeast(left), 0f))

            // Le bevande: un punto sull'asse all'ora in cui le hai prese
            todayDoses.forEach { d ->
                if (d.atMillis in from..to) {
                    drawCircle(surface, 5.dp.toPx(), Offset(px(d.atMillis), h))
                    drawCircle(color, 3.5.dp.toPx(), Offset(px(d.atMillis), h))
                }
            }

            // Adesso
            if (now != null && now in from..to) {
                val nx = px(now)
                drawLine(cursor.copy(alpha = .25f), Offset(nx, 0f), Offset(nx, h), 1.dp.toPx())
                drawCircle(surface, 6.dp.toPx(), Offset(nx, py(Caffeine.level(doses, now))))
                drawCircle(color, 4.5.dp.toPx(), Offset(nx, py(Caffeine.level(doses, now))))
            }

            // Orario scelto toccando
            if (sel != null) {
                val sx = px(sel)
                drawLine(cursor, Offset(sx, 0f), Offset(sx, h), 1.dp.toPx())
                drawCircle(surface, 6.dp.toPx(), Offset(sx, py(Caffeine.level(doses, sel))))
                drawCircle(color, 4.5.dp.toPx(), Offset(sx, py(Caffeine.level(doses, sel))))
            }
        }
    }
}

@Composable
private fun WaterDetailCard(waterMl: Int, mealWaterMl: Int) {
    var editing by remember { mutableStateOf(false) }
    if (editing) WaterGoalDialog(onDismiss = { editing = false })
    var editingSizes by remember { mutableStateOf(false) }
    if (editingSizes) DrinkSizesDialog(water = true, onDismiss = { editingSizes = false })
    val workoutKcal = UnicumAppState.dayData.activities.sumOf { it.calories }
    val goal = waterGoal()
    UnicumCard {
        CardHeader(Icons.Rounded.WaterDrop, tr("Acqua"))
        Spacer(Modifier.height(12.dp))
        WaterBlock(waterMl, goal)
        if (mealWaterMl > 0) {
            Spacer(Modifier.height(8.dp))
            Text(tr("Di cui %s registrati nei pasti.", waterText(mealWaterMl)), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption)
        }
        Spacer(Modifier.height(10.dp))
        val extra = io.github.peol13.unicum.data.Hydration.extraMl(workoutKcal)
        Text(
            tr("Minimo %s al giorno.", waterText(UserSettings.waterMinMl)) + " " +
                (if (extra > 0) tr("Oggi %s in più per lo sforzo degli allenamenti (%d kcal).", waterText(extra), workoutKcal)
                 else tr("Nei giorni di allenamento sale in base allo sforzo.")),
            color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption
        )
        FlowRow {
            TextButton(onClick = { editing = true }) {
                Text(tr("Cambia il minimo"), color = UnicumPrimary, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold)
            }
            TextButton(onClick = { editingSizes = true }) {
                Text(tr("Modifica le quantità"), color = UnicumPrimary, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun WaterGoalDialog(onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(UserSettings.waterMinMl.toString()) }
    val value = text.toIntOrNull()
    val valid = value != null && value in 500..8000
    UnicumDialog(onDismiss) {
        Text(tr("Minimo dell'acqua"), color = UnicumDark, style = UnicumType.Section, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            textStyle = unicumFieldTextStyle(),
            value = text,
            onValueChange = { text = it.filter(Char::isDigit).take(4) },
            label = { Text(tr("Al giorno")) },
            suffix = { Text("ml") },
            supportingText = { Text(tr("Nei giorni di allenamento l'obiettivo sale da solo in base allo sforzo.")) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = RoundedCornerShape(14.dp),
            colors = unicumFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        UnicumButton(tr("Salva"), enabled = valid, onClick = { UserSettings.chooseWaterMin(value); onDismiss() })
        TextButton(onClick = { UserSettings.chooseWaterMin(null); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
            Text(tr("Torna a 2 L"), color = UnicumPrimary)
        }
    }
}

@Composable
private fun DrinkListCard(drinks: List<Drink>, meals: List<io.github.peol13.unicum.data.Meal>) {
    val context = LocalContext.current
    // Una riga per bevanda e per alimento dei pasti che porta acqua o caffeina, tutte in ordine di orario;
    // la X toglie la bevanda, o l'alimento dal suo pasto (con "Ripristina" in entrambi i casi)
    class Line(val minute: Int, val title: String, val detail: String, val onDelete: () -> Unit)
    val lines = drinks.map { d ->
        Line(
            Caffeine.minuteOfDay(d.takenAt), d.label,
            listOfNotNull(d.ml.takeIf { it > 0 }?.let { "$it ml" }, d.caffeineMg.roundToInt().takeIf { it > 0 }?.let { "$it mg" }).joinToString(" · ")
        ) { UnicumAppState.removeDrink(context, d) }
    } + meals.map { m ->
        val mg = io.github.peol13.unicum.data.MealDrinks.caffeineMg(m.name, m.quantityGrams).roundToInt()
        val unit = if (io.github.peol13.unicum.data.MealDrinks.isLiquid(m.name)) "ml" else "g"
        Line(
            m.minuteOfDay ?: MealTime.typical(m.mealType), io.github.peol13.unicum.data.FoodNames.label(m.name),
            listOfNotNull("${m.quantityGrams} $unit", mg.takeIf { it > 0 }?.let { "$it mg" }, MealTime.label(m.mealType)).joinToString(" · ")
        ) { UnicumAppState.removeMeal(context, m) }
    }
    UnicumCard {
        Text(tr("Bevande del giorno"), color = UnicumDark, style = UnicumType.Card, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        if (lines.isEmpty()) {
            Text(
                tr("Nessuna bevanda registrata: usa i pulsanti qui sopra o il +."),
                color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail
            )
        }
        lines.sortedBy { it.minute }.forEach { l ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(MealTime.format(l.minute), color = UnicumDark.copy(alpha = .55f), style = UnicumType.Detail, modifier = Modifier.width(52.dp))
                Column(Modifier.weight(1f)) {
                    Text(l.title, color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium)
                    Text(l.detail, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption)
                }
                Icon(
                    Icons.Rounded.Close, tr("Elimina"), tint = UnicumDark.copy(alpha = .45f),
                    modifier = Modifier.size(36.dp).clickable(onClick = l.onDelete).padding(8.dp)
                )
            }
        }
    }
}

/** Ultimi 7 o 30 giorni: acqua rispetto all'obiettivo e caffeina rispetto al limite. */
@Composable
private fun DrinkHistoryCard() {
    val context = LocalContext.current
    var range by remember { mutableStateOf(0) }
    val days = if (range == 0) 7 else 30
    val end = DateUtils.parse(UnicumAppState.selectedDate)
    val history by produceState<List<DrinkHistoryDay>?>(null, days, end, UnicumAppState.drinkDay) {
        value = DrinkData.history(context, days, end)
    }
    UnicumCard {
        Text(tr("Andamento"), color = UnicumDark, style = UnicumType.Card, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        UnicumSegmented(listOf(tr("7 giorni"), tr("30 giorni")), range, { range = it })
        val h = history ?: return@UnicumCard
        val tracked = h.filter { it.tracked }
        Spacer(Modifier.height(14.dp))
        Text(
            if (tracked.isEmpty()) tr("Acqua") else tr("Acqua · media %s nei giorni registrati", waterText(tracked.sumOf { it.waterMl } / tracked.size)),
            color = UnicumDark.copy(alpha = .7f), style = UnicumType.Caption
        )
        Spacer(Modifier.height(6.dp))
        GoalBars(h.map { it.waterMl }, h.map { it.goalMl }, UnicumSecondary, h.map { it.date })
        Spacer(Modifier.height(14.dp))
        Text(
            if (tracked.isEmpty()) tr("Caffeina") else tr("Caffeina · media %d mg nei giorni registrati", tracked.sumOf { it.caffeineMg } / tracked.size),
            color = UnicumDark.copy(alpha = .7f), style = UnicumType.Caption
        )
        Spacer(Modifier.height(6.dp))
        GoalBars(h.map { it.caffeineMg }, h.map { Caffeine.DAILY_LIMIT_MG }, CaffeineColor, h.map { it.date }, overIsBad = true)
    }
}

/** Barre per giorno con la linea dell'obiettivo (o del limite: oltre, la barra diventa terracotta). */
@Composable
private fun GoalBars(values: List<Int>, goals: List<Int>, color: Color, dates: List<LocalDate>, overIsBad: Boolean = false) {
    val alert = CaffeineAlertColor
    val track = UnicumDark.copy(alpha = .06f)
    val goalColor = UnicumDark.copy(alpha = .35f)
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(color = UnicumDark.copy(alpha = .45f), fontSize = 10.sp)
    val max = (values + goals).maxOrNull()?.coerceAtLeast(1) ?: 1
    Canvas(Modifier.fillMaxWidth().height(if (values.size <= 7) 96.dp else 80.dp)) {
        val bottom = if (values.size <= 7) 14.dp.toPx() else 0f
        val h = size.height - bottom
        val n = values.size.coerceAtLeast(1)
        val slot = size.width / n
        val barW = (slot * if (n <= 7) .5f else .6f)
        values.forEachIndexed { i, v ->
            val x = slot * i + (slot - barW) / 2
            drawRoundRect(track, Offset(x, 0f), androidx.compose.ui.geometry.Size(barW, h), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
            if (v > 0) {
                val bh = v.toFloat() / max * h
                val c = if (overIsBad && v > goals[i]) alert else color
                drawRoundRect(c, Offset(x, h - bh), androidx.compose.ui.geometry.Size(barW, bh), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
            }
            val gy = h - goals[i].toFloat() / max * h
            drawLine(goalColor, Offset(slot * i, gy), Offset(slot * (i + 1), gy), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
            if (n <= 7) {
                val t = measurer.measure(DateUtils.weekdayInitial(dates[i]), labelStyle)
                drawText(t, topLeft = Offset(slot * i + (slot - t.size.width) / 2, h + 2.dp.toPx()))
            }
        }
    }
}

/** Cosa dicono i tuoi dati: caffeina e sonno, caffeina e corsa, acqua e recupero. */
@Composable
private fun DrinkInsightsCard() {
    val context = LocalContext.current
    val end = DateUtils.parse(UnicumAppState.selectedDate)
    val insights by produceState<List<DrinkInsight>?>(null, end, UnicumAppState.drinkDay) {
        value = runCatching { DrinkData.insights(context, end) }.getOrDefault(emptyList())
    }
    UnicumCard {
        CardHeader(Icons.Rounded.Insights, tr("Cosa dicono i tuoi dati"))
        Spacer(Modifier.height(4.dp))
        val list = insights
        if (list == null) {
            Text(tr("Sto confrontando i giorni…"), color = UnicumDark.copy(alpha = .55f), style = UnicumType.Detail)
            return@UnicumCard
        }
        list.forEach { i ->
            Spacer(Modifier.height(10.dp))
            Text(i.title, color = UnicumDark, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(i.text, color = UnicumDark.copy(alpha = if (i.ready) .85f else .55f), style = UnicumType.Detail)
            if (i.ready) Text(
                tr("Su %d casi contro %d.", i.casesWith, i.casesWithout),
                color = UnicumDark.copy(alpha = .45f), style = UnicumType.Note
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            tr("Contano solo i giorni con almeno una bevanda registrata. Sono confronti tra i tuoi giorni, non cause: più giorni registri, più sono affidabili."),
            color = UnicumDark.copy(alpha = .5f), style = UnicumType.Note
        )
    }
}

// ------------------------------------------------------------------
// Aggiungere una bevanda
// ------------------------------------------------------------------

/**
 * Scelta del tipo, quantità, caffeina (calcolata, modificabile) e orario. Con [caffeineOnly] si vedono solo le
 * bevande con caffeina.
 */
@Composable
fun AddDrinkDialog(caffeineOnly: Boolean = false, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    var kindKey by remember { mutableStateOf(DrinkKinds.ESPRESSO.key) }
    val kind = DrinkKinds.byKey(kindKey)
    var mlText by remember { mutableStateOf(DrinkKinds.ESPRESSO.ml.toString()) }
    var mgText by remember { mutableStateOf(DrinkKinds.ESPRESSO.caffeineMg.toString()) }
    var mgTouched by remember { mutableStateOf(false) }
    var minute by remember { mutableStateOf(if (UnicumAppState.isToday) MealTime.now() else 12 * 60) }
    var minuteTouched by remember { mutableStateOf(false) }
    val ml = mlText.toIntOrNull() ?: 0
    // La caffeina segue la quantità finché non la scrivi a mano
    LaunchedEffect(kindKey, ml) {
        if (!mgTouched && kind != null) mgText = kind.caffeineFor(ml).roundToInt().toString()
    }
    val mg = mgText.toIntOrNull() ?: 0
    val noMl = kind != null && kind.ml == 0
    val valid = (noMl || ml in 1..3000) && mg in 0..1000 && (ml > 0 || mg > 0) && (!caffeineOnly || mg > 0)
    val kinds = if (caffeineOnly) DrinkKinds.ALL.filter { it.caffeineMg > 0 } else DrinkKinds.ALL

    UnicumDialog(onDismiss, spacing = 12.dp) {
        Text(if (caffeineOnly) tr("Aggiungi caffeina") else tr("Aggiungi una bevanda"), color = UnicumDark, style = UnicumType.Section, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (kinds.map { it.key } + DrinkKinds.OTHER_KEY).forEach { key ->
                UnicumChip(DrinkKinds.label(key), selected = key == kindKey, compact = true, onClick = {
                    kindKey = key
                    mgTouched = false
                    DrinkKinds.byKey(key)?.let { mlText = it.ml.toString() } ?: run { mlText = "250"; mgText = "0" }
                })
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Orario"), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            MealTimePill(minute, { minute = it; minuteTouched = true }, title = tr("Orario della bevanda"))
        }
        if (!noMl) OutlinedTextField(
            textStyle = unicumFieldTextStyle(),
            value = mlText,
            onValueChange = { mlText = it.filter(Char::isDigit).take(4) },
            label = { Text(tr("Quantità")) },
            suffix = { Text("ml") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = RoundedCornerShape(14.dp),
            colors = unicumFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            textStyle = unicumFieldTextStyle(),
            value = mgText,
            onValueChange = { mgText = it.filter(Char::isDigit).take(4); mgTouched = true },
            label = { Text(tr("Caffeina")) },
            suffix = { Text("mg") },
            supportingText = { Text(tr("Valore medio per questa quantità: puoi cambiarlo se conosci quello esatto.")) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = RoundedCornerShape(14.dp),
            colors = unicumFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        UnicumButton(tr("Aggiungi"), enabled = valid, onClick = {
            haptics.confirm()
            UnicumAppState.addDrink(context, kindKey, if (noMl) 0 else ml, mg.toFloat(), minute.takeIf { minuteTouched || !UnicumAppState.isToday })
            onDismiss()
        })
        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text(tr("Annulla"), color = UnicumDark.copy(alpha = .7f))
        }
    }
}

/** Acqua in una quantità diversa da quelle fisse: si sceglie o si scrive, con l'orario. */
@Composable
private fun AddWaterDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    var mlText by remember { mutableStateOf(DrinkKinds.WATER_FREE.ml.toString()) }
    var minute by remember { mutableStateOf(if (UnicumAppState.isToday) MealTime.now() else 12 * 60) }
    var minuteTouched by remember { mutableStateOf(false) }
    val ml = mlText.toIntOrNull() ?: 0

    UnicumDialog(onDismiss, spacing = 12.dp) {
        Text(tr("Aggiungi acqua"), color = UnicumDark, style = UnicumType.Section, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(100, 250, 330, 750, 1000, 1500).forEach { v ->
                UnicumChip(waterText(v), selected = v == ml, compact = true, onClick = { mlText = v.toString() })
            }
        }
        NumberField(mlText, { mlText = it }, tr("Quantità"), "ml")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Orario"), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            MealTimePill(minute, { minute = it; minuteTouched = true }, title = tr("Orario della bevanda"))
        }
        UnicumButton(tr("Aggiungi"), enabled = ml in 1..3000, onClick = {
            haptics.confirm()
            UnicumAppState.addDrink(context, DrinkKinds.WATER_FREE.key, ml, 0f, minute.takeIf { minuteTouched || !UnicumAppState.isToday })
            onDismiss()
        })
        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text(tr("Annulla"), color = UnicumDark.copy(alpha = .7f))
        }
    }
}

/** "600 ml", "80 mg" o "200 ml · 80 mg". */
private fun sizeText(k: DrinkKinds.Kind): String =
    listOfNotNull(k.ml.takeIf { it > 0 }?.let { "$it ml" }, k.caffeineMg.takeIf { it > 0 }?.let { "$it mg" }).joinToString(" · ")

/** Le bevande fisse (acqua o con caffeina): toccandone una si cambiano i suoi ml e la caffeina. */
@Composable
private fun DrinkSizesDialog(water: Boolean, onDismiss: () -> Unit) {
    var editingKey by remember { mutableStateOf<String?>(null) }
    val kinds = DrinkKinds.ALL.filter { (it.group == DrinkKinds.Group.WATER) == water }
    val editing = kinds.firstOrNull { it.key == editingKey }

    UnicumDialog(onDismiss, spacing = 12.dp) {
        if (editing == null) {
            Text(tr("Modifica le quantità"), color = UnicumDark, style = UnicumType.Section, fontWeight = FontWeight.SemiBold)
            Column {
                kinds.forEach { k ->
                    Row(
                        Modifier.fillMaxWidth().clickable { editingKey = k.key }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(k.label, color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Text(sizeText(k), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail)
                        Spacer(Modifier.width(10.dp))
                        Icon(Icons.Rounded.Edit, tr("Modifica"), tint = UnicumPrimary, modifier = Modifier.size(18.dp))
                    }
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Chiudi"), color = UnicumPrimary)
            }
        } else {
            DrinkSizeEditor(editing, onDone = { editingKey = null })
        }
    }
}

@Composable
private fun ColumnScope.DrinkSizeEditor(kind: DrinkKinds.Kind, onDone: () -> Unit) {
    val standard = DrinkKinds.DEFAULTS.first { it.key == kind.key }
    val hasMl = standard.ml > 0
    val hasMg = standard.caffeineMg > 0
    var mlText by remember(kind.key) { mutableStateOf(kind.ml.toString()) }
    var mgText by remember(kind.key) { mutableStateOf(kind.caffeineMg.toString()) }
    val ml = if (hasMl) mlText.toIntOrNull() ?: 0 else 0
    val mg = if (hasMg) mgText.toIntOrNull() ?: 0 else 0
    val valid = (!hasMl || ml in 1..3000) && (!hasMg || mg in 1..1000)

    Text(kind.label, color = UnicumDark, style = UnicumType.Section, fontWeight = FontWeight.SemiBold)
    if (hasMl) NumberField(mlText, { mlText = it }, tr("Quantità"), "ml")
    if (hasMg) NumberField(mgText, { mgText = it }, tr("Caffeina"), "mg")
    UnicumButton(tr("Salva"), enabled = valid, onClick = { UserSettings.chooseDrinkSize(kind.key, DrinkKinds.Size(ml, mg)); onDone() })
    if (kind != standard) {
        TextButton(onClick = { UserSettings.chooseDrinkSize(kind.key, null); onDone() }, modifier = Modifier.fillMaxWidth()) {
            Text(tr("Torna a %s", sizeText(standard)), color = UnicumPrimary)
        }
    }
    TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
        Text(tr("Indietro"), color = UnicumDark.copy(alpha = .7f))
    }
}

@Composable
private fun NumberField(value: String, onChange: (String) -> Unit, label: String, suffix: String) {
    OutlinedTextField(
        textStyle = unicumFieldTextStyle(),
        value = value,
        onValueChange = { onChange(it.filter(Char::isDigit).take(4)) },
        label = { Text(label) },
        suffix = { Text(suffix) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(14.dp),
        colors = unicumFieldColors(),
        modifier = Modifier.fillMaxWidth()
    )
}
