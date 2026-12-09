package io.github.peol13.unicum.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.activity.compose.BackHandler
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.peol13.unicum.UnicumAppState
import io.github.peol13.unicum.data.DateUtils
import io.github.peol13.unicum.data.FoodNames
import io.github.peol13.unicum.data.FoodPortions
import io.github.peol13.unicum.data.Meal
import io.github.peol13.unicum.data.MealPlan
import io.github.peol13.unicum.data.PlanFood
import io.github.peol13.unicum.data.PlanTotals
import io.github.peol13.unicum.data.UnicumRepository
import io.github.peol13.unicum.data.UserSettings
import io.github.peol13.unicum.i18n.lnum
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.i18n.trp
import io.github.peol13.unicum.ui.Route
import io.github.peol13.unicum.ui.components.AddMealDialog
import io.github.peol13.unicum.ui.components.DateStepper
import io.github.peol13.unicum.ui.components.GramsInput
import io.github.peol13.unicum.ui.components.NutritionSummary
import io.github.peol13.unicum.ui.components.PortionOrGramsInput
import io.github.peol13.unicum.ui.components.ProfileAvatar
import io.github.peol13.unicum.ui.components.ScreenTitle
import io.github.peol13.unicum.ui.components.SheetLabel
import io.github.peol13.unicum.ui.components.ThinProgress
import io.github.peol13.unicum.ui.components.UnicumButton
import io.github.peol13.unicum.ui.components.UnicumCard
import io.github.peol13.unicum.ui.components.UnicumDialog
import io.github.peol13.unicum.ui.components.UnicumScreen
import io.github.peol13.unicum.ui.components.UnicumSegmented
import io.github.peol13.unicum.ui.components.UnicumSheet
import io.github.peol13.unicum.ui.components.fmtGrams
import io.github.peol13.unicum.ui.components.foodCategoryIcon
import io.github.peol13.unicum.ui.components.IconBadge
import io.github.peol13.unicum.ui.components.DeleteRed
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumBackground
import io.github.peol13.unicum.ui.components.CardHeader
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumOnPrimary
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumSurface
import io.github.peol13.unicum.ui.theme.UnicumType
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Giorno da aprire nel piano dei pasti (toccato nel Riepilogo o nella Home); null = oggi. */
internal var mealPlanStartDay: String? = null

/** Apre il piano dei pasti sul giorno [date]. */
internal fun openMealPlan(onNavigate: (Route) -> Unit, date: String) {
    mealPlanStartDay = date
    onNavigate(Route.Pasti)
}

/**
 * Il piano dei pasti della settimana (fino all'8/12/2026 era la tab Pasti; ora si apre da "Dettagli" nella card del
 * Riepilogo e dalla card della Home). Solo i nomi dei cibi, niente pesi né calorie (scelta dell'utente dell'8/12): i
 * giorni della settimana, i pasti del giorno scelto, "Copia" e la lista della spesa. I cibi si scelgono con lo stesso
 * dialog della registrazione del pasto; quando si registra un pasto, "Prendi dal piano" lo copia nel Diario.
 */
@Composable
fun PastiScreen(onNavigate: (Route) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val today = DateUtils.today()
    var dayText by rememberSaveable { mutableStateOf(mealPlanStartDay ?: today.toString()) }
    val day = DateUtils.parse(dayText)
    val monday = DateUtils.weekStart(day)
    MealPlan.data // si ridisegna a ogni modifica del piano

    var editingType by remember { mutableStateOf<String?>(null) }
    var copying by remember { mutableStateOf(false) }
    var shopping by remember { mutableStateOf(false) }

    editingType?.let { type ->
        AddMealDialog(
            initialMealType = type,
            date = dayText,
            onDismiss = { editingType = null },
            planItems = MealPlan.meal(dayText, type),
            onConfirmPlan = { foods -> MealPlan.setMeal(dayText, type, foods); editingType = null }
        )
    }
    if (copying) CopyWeekDialog(monday, onDismiss = { copying = false })
    if (shopping) ShoppingSheet(monday, onDismiss = { shopping = false })

    UnicumScreen(
        selectedItem = Route.Pasti,
        onNavigate = onNavigate,
        // Swipe = settimana prima o dopo, come le frecce
        onSwipeDay = { dir -> dayText = day.plusWeeks(dir.toLong()).toString(); true }
    ) {
        PageHeader(tr("Piano dei pasti"), tr("Cosa mangerai questa settimana"), onBack)
        Spacer(Modifier.height(14.dp))
        DateStepper(
            label = if (monday == DateUtils.weekStart(today)) tr("Questa settimana") else DateUtils.weekLabel(monday),
            subtitle = if (monday == DateUtils.weekStart(today)) DateUtils.weekLabel(monday) else monday.year.toString(),
            onPrevious = { dayText = day.minusDays(7).toString() },
            onNext = { dayText = day.plusDays(7).toString() },
            canGoNext = true
        )
        Spacer(Modifier.height(10.dp))
        PlanDayStrip(monday, day, onPick = { dayText = it.toString() })
        MealPlan.TYPES.forEach { type ->
            Spacer(Modifier.height(12.dp))
            val foods = MealPlan.meal(dayText, type)
            PlanMealCard(
                type = type,
                foods = foods,
                onEdit = { editingType = type },
                onRemove = { i -> MealPlan.setMeal(dayText, type, foods.toMutableList().also { it.removeAt(i) }) }
            )
        }
        if (!MealPlan.hasDay(dayText)) {
            Spacer(Modifier.height(10.dp))
            Text(
                tr("Tocca Aggiungi in un pasto e scegli i cibi: basta un tocco per cibo."),
                color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption, lineHeight = 16.sp
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WeekAction(Icons.Rounded.ContentCopy, tr("Copia"), Modifier.weight(1f)) { copying = true }
            WeekAction(Icons.Rounded.ShoppingCart, tr("Lista della spesa"), Modifier.weight(1f)) { shopping = true }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * I 7 giorni della settimana: iniziale e numero; un puntino sotto i giorni con qualcosa in programma. Il giorno scelto
 * è pieno, oggi ha il bordo.
 */
@Composable
internal fun PlanDayStrip(monday: LocalDate, selected: LocalDate, onPick: (LocalDate) -> Unit) {
    val today = DateUtils.today()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        DateUtils.weekDays(monday).forEach { d ->
            val on = d == selected
            val shape = RoundedCornerShape(14.dp)
            Column(
                Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(if (on) UnicumPrimary else UnicumBackground)
                    .border(1.dp, if (d == today && !on) UnicumPrimary else UnicumAccent.copy(alpha = .5f), shape)
                    .clickable { onPick(d) }
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val fg = if (on) UnicumOnPrimary else UnicumDark
                Text(DateUtils.weekdayInitial(d), color = fg.copy(alpha = .7f), style = UnicumType.Note)
                Text("${d.dayOfMonth}", color = fg, style = UnicumType.Body, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier.size(5.dp).clip(RoundedCornerShape(50))
                        .background(if (MealPlan.hasDay(d.toString())) (if (on) UnicumOnPrimary else UnicumPrimary) else androidx.compose.ui.graphics.Color.Transparent)
                )
            }
        }
    }
}

/** Un pasto del piano: i nomi dei cibi (la × li toglie) e "Aggiungi"/"Modifica", che apre la scelta dei cibi. */
@Composable
private fun PlanMealCard(type: String, foods: List<PlanFood>, onEdit: () -> Unit, onRemove: (Int) -> Unit) {
    UnicumCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Rounded.Restaurant, size = 34.dp)
            Spacer(Modifier.width(10.dp))
            Text(MealPlan.label(type), color = UnicumDark, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Row(
                Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onEdit).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(if (foods.isEmpty()) Icons.Rounded.Add else Icons.Rounded.Edit, null, tint = UnicumPrimary, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (foods.isEmpty()) tr("Aggiungi") else tr("Modifica"), color = UnicumPrimary, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold)
            }
        }
        if (foods.isEmpty()) {
            Text(tr("Niente in programma."), color = UnicumDark.copy(alpha = .5f), style = UnicumType.Caption)
        } else {
            Spacer(Modifier.height(2.dp))
            foods.forEachIndexed { i, f ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(UnicumAccent.copy(alpha = .3f)))
                Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        FoodNames.label(f.food.name), color = UnicumDark, style = UnicumType.Body,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onRemove(i) }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.Close, tr("Togli dal piano"), tint = UnicumDark.copy(alpha = .4f), modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier.clip(shape).border(1.dp, UnicumPrimary.copy(alpha = .5f), shape).clickable(onClick = onClick).padding(vertical = 13.dp, horizontal = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = UnicumPrimary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = UnicumPrimary, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** I pasti di un giorno in breve: "Colazione  latte, biscotti" per riga (lo spuntino solo se c'è). */
@Composable
private fun PlanDaySummary(date: String) {
    MealPlan.shownTypes(date).forEach { type ->
        val foods = MealPlan.meal(date, type)
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
            Text(
                MealPlan.label(type), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail,
                fontWeight = FontWeight.Medium, modifier = Modifier.width(92.dp)
            )
            Text(
                if (foods.isEmpty()) "–" else foods.joinToString(", ") { FoodNames.label(it.food.name) },
                color = if (foods.isEmpty()) UnicumDark.copy(alpha = .4f) else UnicumDark,
                style = UnicumType.Detail, modifier = Modifier.weight(1f)
            )
        }
    }
}

/**
 * Card del Riepilogo (la prima in alto): i 7 giorni della settimana [monday]; toccandone uno, sotto, i suoi pasti in
 * breve. "Dettagli" apre il piano dei pasti su quel giorno.
 */
@Composable
internal fun WeekMealsCard(monday: LocalDate, onNavigate: (Route) -> Unit) {
    val today = DateUtils.today()
    val days = DateUtils.weekDays(monday)
    var picked by rememberSaveable(monday) { mutableStateOf((if (today in days) today else monday).toString()) }
    MealPlan.data // si ridisegna a ogni modifica del piano
    UnicumCard {
        CardHeader(
            Icons.Rounded.Restaurant, tr("Pasti della settimana"),
            action = tr("Dettagli"), onAction = { openMealPlan(onNavigate, picked) }
        )
        Spacer(Modifier.height(12.dp))
        PlanDayStrip(monday, DateUtils.parse(picked), onPick = { picked = it.toString() })
        Spacer(Modifier.height(8.dp))
        if (MealPlan.hasDay(picked)) PlanDaySummary(picked)
        else EmptyPlanLine(onClick = { openMealPlan(onNavigate, picked) })
    }
}

/** Card facoltativa della Home: i pasti del piano del giorno scelto (di solito oggi). Tocco = piano dei pasti. */
@Composable
internal fun TodayPlanCard(date: String, onNavigate: (Route) -> Unit) {
    MealPlan.data // si ridisegna a ogni modifica del piano
    val d = DateUtils.parse(date)
    val title = if (d == DateUtils.today()) tr("Pasti di oggi")
        else tr("Piano di %s", DateUtils.relativeLabel(d).lowercase(io.github.peol13.unicum.i18n.I18n.locale))
    UnicumCard(onClick = { openMealPlan(onNavigate, date) }) {
        CardHeader(Icons.Rounded.Restaurant, title, action = tr("Dettagli"), onAction = { openMealPlan(onNavigate, date) })
        Spacer(Modifier.height(6.dp))
        if (MealPlan.hasDay(date)) PlanDaySummary(date)
        else EmptyPlanLine(onClick = { openMealPlan(onNavigate, date) })
    }
}

@Composable
private fun EmptyPlanLine(onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(tr("Niente in programma"), color = UnicumDark.copy(alpha = .5f), style = UnicumType.Detail, modifier = Modifier.weight(1f))
        Icon(Icons.Rounded.Add, null, tint = UnicumPrimary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(tr("Programma"), color = UnicumPrimary, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Copia in questa settimana il piano della settimana prima oppure quello che hai mangiato davvero la settimana prima
 * (i giorni copiati sostituiscono quelli in programma).
 */
@Composable
private fun CopyWeekDialog(monday: LocalDate, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val prev = monday.minusDays(7)
    val prevHasPlan = DateUtils.weekDays(prev).any { MealPlan.hasDay(it.toString()) }
    val hasPlan = DateUtils.weekDays(monday).any { MealPlan.hasDay(it.toString()) }
    UnicumDialog(onDismiss = onDismiss) {
        Text(tr("Copia in questa settimana"), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
        if (hasPlan) {
            Text(
                tr("I giorni copiati sostituiscono quelli già in programma."),
                color = UnicumDark.copy(alpha = .65f), style = UnicumType.Detail
            )
        }
        if (prevHasPlan) {
            UnicumButton(tr("Il piano della settimana scorsa"), onClick = { MealPlan.copyWeek(prev, monday); onDismiss() })
        }
        UnicumButton(tr("Quello che ho mangiato la settimana scorsa"), onClick = {
            scope.launch {
                copyEatenWeek(context, prev, monday)
                onDismiss()
            }
        })
        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text(tr("Annulla"), color = UnicumDark.copy(alpha = .7f))
        }
    }
}

/** Il piano della settimana dal lunedì [to] da quello che hai mangiato nella settimana dal lunedì [from]. */
private suspend fun copyEatenWeek(context: android.content.Context, from: LocalDate, to: LocalDate) {
    val eaten = (0 until 7).associateWith { i ->
        runCatching { UnicumRepository.loadMeals(context, from.plusDays(i.toLong()).toString()) }.getOrDefault(emptyList())
    }.filterValues { it.isNotEmpty() }
    val names = eaten.values.flatten().map { it.name }.distinct()
    val foods = runCatching { UnicumRepository.foodsNamed(context, names) }.getOrDefault(emptyList())
    val byName = (foods + UserSettings.customFoods).associateBy { it.name }
    MealPlan.copyEaten(eaten, byName, to)
}

/**
 * La lista della spesa della settimana: solo i nomi (×N se un cibo torna più volte), da spuntare quando l'hai preso o
 * se l'hai già in casa (le spunte restano, per settimana; quelli spuntati scendono in fondo). "Copia" mette negli
 * appunti quello che manca.
 */
@Composable
private fun ShoppingSheet(monday: LocalDate, onDismiss: () -> Unit) {
    val today = DateUtils.today()
    // Della settimana in corso contano i giorni da oggi in poi (il resto è già mangiato)
    val days = DateUtils.weekDays(monday).filter { monday != DateUtils.weekStart(today) || !it.isBefore(today) }.map { it.toString() }
    val items = remember(MealPlan.data.days, monday) { MealPlan.shoppingList(days) }
    val done = MealPlan.shoppingDone(monday)
    val (taken, missing) = items.partition { it.name in done }
    val clipboard = LocalClipboardManager.current
    fun times(n: Int) = if (n > 1) "×$n" else ""
    UnicumSheet(
        onDismiss = onDismiss,
        title = tr("Lista della spesa"),
        subtitle = if (monday == DateUtils.weekStart(today)) tr("Da oggi a domenica") else DateUtils.weekLabel(monday),
        spacing = 0.dp
    ) {
        if (items.isEmpty()) {
            Text(tr("Niente in programma in questi giorni."), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail)
            return@UnicumSheet
        }
        missing.forEach { item -> ShoppingRow(FoodNames.label(item.name), times(item.times), checked = false) { MealPlan.toggleShopping(monday, item.name) } }
        if (missing.isEmpty()) {
            Text(tr("Hai già tutto."), color = UnicumPrimary, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 8.dp))
        }
        taken.forEach { item -> ShoppingRow(FoodNames.label(item.name), times(item.times), checked = true) { MealPlan.toggleShopping(monday, item.name) } }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (taken.isNotEmpty()) TextButton(onClick = { MealPlan.clearShopping(monday) }) {
                Text(tr("Togli le spunte"), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail)
            }
            Spacer(Modifier.weight(1f))
            if (missing.isNotEmpty()) TextButton(onClick = {
                clipboard.setText(AnnotatedString(missing.joinToString("\n") { "• " + FoodNames.label(it.name) + times(it.times).let { t -> if (t.isEmpty()) "" else " $t" } }))
                onDismiss()
            }) {
                Icon(Icons.Rounded.ContentCopy, null, tint = UnicumPrimary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (taken.isEmpty()) tr("Copia la lista") else tr("Copia quello che manca"), color = UnicumPrimary, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Una riga della lista della spesa: cerchio da spuntare, nome e ×N; spuntata = barrata e più chiara. */
@Composable
private fun ShoppingRow(name: String, amount: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onToggle).padding(vertical = 7.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            if (checked) tr("Preso") else tr("Da prendere"),
            tint = if (checked) UnicumPrimary else UnicumDark.copy(alpha = .4f), modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        val alpha = if (checked) .45f else 1f
        Text(
            name, color = UnicumDark.copy(alpha = alpha), style = UnicumType.Body, modifier = Modifier.weight(1f),
            textDecoration = if (checked) TextDecoration.LineThrough else null
        )
        Text(amount, color = UnicumDark.copy(alpha = .5f * alpha), style = UnicumType.Detail, textAlign = TextAlign.End)
    }
}
