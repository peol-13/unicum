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
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.activity.compose.BackHandler
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.material3.Icon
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
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumOnPrimary
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumSurface
import io.github.peol13.unicum.ui.theme.UnicumType
import kotlinx.coroutines.launch
import java.time.LocalDate

/** "~" davanti alle calorie stimate (cibi senza quantità). */
private fun approx(t: PlanTotals): String = if (t.isEstimate) "~" else ""

/**
 * Tab Pasti (1.4.0): il piano alimentare della settimana. Scheda **Giorno** = i pasti di un giorno con i cibi e le
 * calorie rispetto all'obiettivo; scheda **Settimana** = i 7 giorni a colpo d'occhio, piano contro mangiato, copia e
 * lista della spesa. I cibi si scelgono con lo stesso dialog della registrazione del pasto; le quantità sono
 * facoltative. Quando si registra un pasto, "Prendi dal piano" lo copia nel Diario.
 */
@Composable
fun PastiScreen(onNavigate: (Route) -> Unit) {
    val context = LocalContext.current.applicationContext
    val today = DateUtils.today()
    var dayText by rememberSaveable { mutableStateOf(today.toString()) }
    val day = DateUtils.parse(dayText)
    val monday = DateUtils.weekStart(day)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Giorno aperto dalla scheda Settimana: Indietro torna alla Settimana (non alla Home)
    var fromWeek by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = tab == 0 && fromWeek) { tab = 1; fromWeek = false }
    val plan = MealPlan.data
    val noWeights = plan.noWeights
    val goal = UserSettings.intakeGoalKcal

    // Quello che hai mangiato davvero nei giorni della settimana (per il confronto col piano)
    val eaten by produceState(emptyMap<String, List<Meal>>(), monday, UnicumAppState.dayData) {
        value = DateUtils.weekDays(monday).filter { !it.isAfter(today) }
            .associate { d -> d.toString() to runCatching { UnicumRepository.loadMeals(context, d.toString()) }.getOrDefault(emptyList()) }
    }

    var editingType by remember { mutableStateOf<String?>(null) }
    var editingFood by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var copying by remember { mutableStateOf(false) }
    var shopping by remember { mutableStateOf(false) }
    var intro by remember { mutableStateOf(!plan.introDone) }

    editingType?.let { type ->
        AddMealDialog(
            initialMealType = type,
            date = dayText,
            onDismiss = { editingType = null },
            planItems = MealPlan.meal(dayText, type),
            onConfirmPlan = { foods -> MealPlan.setMeal(dayText, type, foods); editingType = null }
        )
    }
    editingFood?.let { (type, i) ->
        val foods = MealPlan.meal(dayText, type)
        foods.getOrNull(i)?.let { f ->
            PlanFoodSheet(
                food = f,
                noWeights = noWeights,
                onDismiss = { editingFood = null },
                onSave = { new -> MealPlan.setMeal(dayText, type, foods.toMutableList().also { it[i] = new }); editingFood = null },
                onRemove = { MealPlan.setMeal(dayText, type, foods.toMutableList().also { it.removeAt(i) }); editingFood = null }
            )
        }
    }
    if (copying) CopyWeekDialog(monday, onDismiss = { copying = false })
    if (shopping) ShoppingSheet(monday, onDismiss = { shopping = false })
    if (intro) PlanIntroSheet(monday, onDone = { intro = false })

    UnicumScreen(
        selectedItem = Route.Pasti,
        onNavigate = onNavigate,
        // Swipe = settimana prima o dopo, come le frecce
        onSwipeDay = { dir -> dayText = day.plusWeeks(dir.toLong()).toString(); true }
    ) {
        ScreenTitle(tr("Pasti"), tr("Il tuo piano della settimana")) { ProfileAvatar() }
        Spacer(Modifier.height(8.dp))
        DateStepper(
            label = if (monday == DateUtils.weekStart(today)) tr("Questa settimana") else DateUtils.weekLabel(monday),
            subtitle = if (monday == DateUtils.weekStart(today)) DateUtils.weekLabel(monday) else monday.year.toString(),
            onPrevious = { dayText = day.minusDays(7).toString() },
            onNext = { dayText = day.plusDays(7).toString() },
            canGoNext = true
        )
        Spacer(Modifier.height(8.dp))
        UnicumSegmented(listOf(tr("Giorno"), tr("Settimana")), tab, { tab = it; fromWeek = false })
        Spacer(Modifier.height(14.dp))

        if (tab == 0) {
            DayStrip(monday, day, goal, noWeights, onPick = { dayText = it.toString() })
            Spacer(Modifier.height(12.dp))
            if (noWeights) DayFoodsCard(dayText) else DayTotalsCard(dayText, goal, eaten[dayText])
            MealPlan.TYPES.forEach { type ->
                Spacer(Modifier.height(12.dp))
                PlanMealCard(
                    type = type,
                    foods = MealPlan.meal(dayText, type),
                    noWeights = noWeights,
                    onEdit = { editingType = type },
                    onFood = { i -> editingFood = type to i }
                )
            }
            if (!MealPlan.hasDay(dayText)) {
                Spacer(Modifier.height(10.dp))
                Text(
                    if (noWeights) tr("Tocca Aggiungi in un pasto e scegli i cibi: senza pesi basta un tocco per cibo.")
                    else tr("Tocca Aggiungi in un pasto e scegli i cibi come quando registri un pasto. Le quantità sono facoltative."),
                    color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption, lineHeight = 16.sp
                )
            }
        } else {
            WeekAverageCard(monday, goal, noWeights)
            Spacer(Modifier.height(12.dp))
            UnicumCard(padding = 6.dp) {
                DateUtils.weekDays(monday).forEachIndexed { i, d ->
                    if (i > 0) Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(1.dp).background(UnicumAccent.copy(alpha = .3f)))
                    WeekDayRow(d, today, eaten[d.toString()], noWeights, onClick = { dayText = d.toString(); tab = 0; fromWeek = true })
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                WeekAction(Icons.Rounded.ContentCopy, tr("Copia"), Modifier.weight(1f)) { copying = true }
                WeekAction(Icons.Rounded.ShoppingCart, tr("Lista della spesa"), Modifier.weight(1f)) { shopping = true }
            }
            Spacer(Modifier.height(16.dp))
            SheetLabel(tr("Pesi e calorie nel piano"))
            Spacer(Modifier.height(6.dp))
            UnicumSegmented(
                listOf(tr("Con i pesi"), tr("Senza pesi")), if (noWeights) 1 else 0,
                { MealPlan.setWithQuantities(it == 0) }
            )
            Spacer(Modifier.height(6.dp))
            Text(
                if (noWeights) tr("Scrivi solo cosa mangerai: niente grammi e niente calorie. La lista della spesa dice quante volte compare ogni cibo.")
                else tr("Per ogni cibo la quantità abituale (si cambia toccandolo): vedi le calorie di ogni giorno rispetto all'obiettivo."),
                color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption, lineHeight = 16.sp
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** I 7 giorni della settimana: iniziale, numero e una barretta alta quanto le calorie del piano rispetto all'obiettivo. */
@Composable
private fun DayStrip(monday: LocalDate, selected: LocalDate, goal: Int, noWeights: Boolean, onPick: (LocalDate) -> Unit) {
    val today = DateUtils.today()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DateUtils.weekDays(monday).forEach { d ->
            val on = d == selected
            val kcal = MealPlan.totals(d.toString()).kcal
            // Senza pesi la barretta dice quanti pasti ci sono in programma (su 4)
            val fill = if (noWeights) MealPlan.TYPES.count { MealPlan.meal(d.toString(), it).isNotEmpty() } / MealPlan.TYPES.size.toFloat()
                else if (kcal > 0 && goal > 0) kcal.toFloat() / goal else 0f
            val shape = RoundedCornerShape(16.dp)
            Column(
                Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(if (on) UnicumPrimary else UnicumSurface)
                    .border(1.dp, if (d == today && !on) UnicumPrimary else UnicumAccent.copy(alpha = .5f), shape)
                    .clickable { onPick(d) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val fg = if (on) UnicumOnPrimary else UnicumDark
                Text(DateUtils.weekdayInitial(d), color = fg.copy(alpha = .7f), style = UnicumType.Note)
                Text("${d.dayOfMonth}", color = fg, style = UnicumType.Body, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(5.dp))
                // Barretta: vuota senza piano, piena all'obiettivo
                Box(Modifier.width(6.dp).height(18.dp).clip(RoundedCornerShape(50)).background(fg.copy(alpha = .15f)), contentAlignment = Alignment.BottomCenter) {
                    if (fill > 0f) {
                        Box(
                            Modifier.fillMaxWidth().fillMaxHeight(fill.coerceIn(.08f, 1f))
                                .clip(RoundedCornerShape(50)).background(if (on) UnicumOnPrimary else UnicumPrimary)
                        )
                    }
                }
            }
        }
    }
}

/** Piano senza pesi: quanti pasti e cibi ci sono in programma nel giorno (niente calorie). */
@Composable
private fun DayFoodsCard(date: String) {
    val d = DateUtils.parse(date)
    val meals = MealPlan.TYPES.count { MealPlan.meal(date, it).isNotEmpty() }
    val foods = MealPlan.day(date).values.sumOf { it.size }
    UnicumCard {
        Text(
            tr("Piano di %s", DateUtils.relativeLabel(d).lowercase(io.github.peol13.unicum.i18n.I18n.locale)),
            color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption, fontWeight = FontWeight.Medium
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$meals/${MealPlan.TYPES.size}", color = UnicumDark, style = UnicumType.Screen, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            Text(tr("pasti in programma"), color = UnicumDark.copy(alpha = .55f), style = UnicumType.Detail, modifier = Modifier.padding(bottom = 5.dp))
        }
        Text(
            if (foods == 0) tr("Ancora niente in programma") else trp(foods, "%d cibo in tutto", "%d cibi in tutto"),
            color = UnicumPrimary, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(10.dp))
        ThinProgress(meals / MealPlan.TYPES.size.toFloat())
    }
}

/** Totale del giorno: calorie del piano rispetto all'obiettivo fisso, macro e (se il giorno è passato) il mangiato. */
@Composable
private fun DayTotalsCard(date: String, goal: Int, eaten: List<Meal>?) {
    val t = MealPlan.totals(date)
    val d = DateUtils.parse(date)
    UnicumCard {
        Text(
            tr("Piano di %s", DateUtils.relativeLabel(d).lowercase(io.github.peol13.unicum.i18n.I18n.locale)),
            color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption, fontWeight = FontWeight.Medium
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(approx(t) + lnum(t.kcal), color = UnicumDark, style = UnicumType.Screen, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            Text(tr("di %s kcal", lnum(goal)), color = UnicumDark.copy(alpha = .55f), style = UnicumType.Detail, modifier = Modifier.padding(bottom = 5.dp))
        }
        val left = goal - t.kcal
        Text(
            when {
                t.kcal == 0 -> tr("Ancora niente in programma")
                left >= 0 -> tr("Ti restano %s kcal", approx(t) + lnum(left))
                else -> tr("%s kcal sopra l'obiettivo", approx(t) + lnum(-left))
            },
            color = if (left < 0 && t.kcal > 0 && io.github.peol13.unicum.data.UserSettings.targetDeficitKcal >= 0) DeleteRed else UnicumPrimary, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(10.dp))
        ThinProgress(if (goal > 0) t.kcal.toFloat() / goal else 0f)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            MacroCell(tr("Proteine"), t.protein, UserSettings.proteinGoal, Modifier.weight(1f))
            MacroCell(tr("Carboidrati"), t.carbs, UserSettings.carbsGoal, Modifier.weight(1f))
            MacroCell(tr("Grassi"), t.fats, UserSettings.fatsGoal, Modifier.weight(1f))
        }
        if (t.isEstimate) {
            Spacer(Modifier.height(8.dp))
            Text(
                tr("Stima: %s senza quantità, contati con una porzione tipica.", trp(t.estimates, "%d cibo", "%d cibi")),
                color = UnicumDark.copy(alpha = .5f), style = UnicumType.Note, lineHeight = 14.sp
            )
        }
        val ate = eaten.orEmpty()
        if (ate.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                (if (d == DateUtils.today()) tr("Mangiate finora: %s kcal", lnum(ate.sumOf { it.calories }))
                else tr("Mangiate davvero: %s kcal", lnum(ate.sumOf { it.calories }))),
                color = UnicumDark.copy(alpha = .65f), style = UnicumType.Caption
            )
        }
    }
}

@Composable
private fun MacroCell(label: String, grams: Float, goal: Int, modifier: Modifier) {
    Column(modifier) {
        Text(label, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Note)
        Text("${fmtGrams(grams)} / $goal g", color = UnicumDark, style = UnicumType.Detail, fontWeight = FontWeight.Medium)
    }
}

/** Un pasto del piano: i suoi cibi (tocco = quantità o togli) e "Aggiungi"/"Modifica" che apre la scelta dei cibi. */
@Composable
private fun PlanMealCard(type: String, foods: List<PlanFood>, noWeights: Boolean, onEdit: () -> Unit, onFood: (Int) -> Unit) {
    val t = PlanTotals.of(foods)
    UnicumCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Rounded.Restaurant, size = 34.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(MealPlan.label(type), color = UnicumDark, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold)
                if (foods.isNotEmpty()) {
                    Text(
                        if (noWeights) trp(foods.size, "%d cibo", "%d cibi") else approx(t) + "${lnum(t.kcal)} kcal",
                        color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption
                    )
                }
            }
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
            Spacer(Modifier.height(4.dp))
            Text(tr("Niente in programma."), color = UnicumDark.copy(alpha = .5f), style = UnicumType.Caption)
        } else {
            Spacer(Modifier.height(6.dp))
            foods.forEachIndexed { i, f ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(UnicumAccent.copy(alpha = .3f)))
                Row(
                    Modifier.fillMaxWidth().clickable { onFood(i) }.padding(vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(FoodNames.label(f.food.name), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (!noWeights)
                        Text(
                            f.grams?.let { "$it g" } ?: tr("senza quantità"),
                            color = UnicumDark.copy(alpha = .5f), style = UnicumType.Note
                        )
                    }
                    if (!noWeights) Text(
                        (if (f.isEstimate) "~" else "") + "${lnum(f.meal.calories)} kcal",
                        color = UnicumDark.copy(alpha = .7f), style = UnicumType.Detail
                    )
                }
            }
        }
    }
}

/** Quantità di un cibo del piano: grammi (o porzioni) oppure "Senza quantità"; in fondo "Togli dal piano". */
@Composable
private fun PlanFoodSheet(food: PlanFood, noWeights: Boolean, onDismiss: () -> Unit, onSave: (PlanFood) -> Unit, onRemove: () -> Unit) {
    var withGrams by remember { mutableStateOf(food.grams != null) }
    var gramsText by remember { mutableStateOf(food.usedGrams.toString()) }
    val grams = gramsText.toIntOrNull() ?: 0
    val f = food.food
    if (noWeights) {
        // Senza pesi non c'è niente da scegliere: si toglie e basta
        UnicumSheet(onDismiss = onDismiss, title = FoodNames.label(f.name)) {
            TextButton(onClick = onRemove, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Togli dal piano"), color = DeleteRed, fontWeight = FontWeight.Medium)
            }
        }
        return
    }
    UnicumSheet(
        onDismiss = onDismiss,
        title = FoodNames.label(f.name),
        subtitle = "${lnum(f.caloriesPer100g)} kcal " + tr("per 100 g")
    ) {
        UnicumSegmented(listOf(tr("Con quantità"), tr("Senza quantità")), if (withGrams) 0 else 1, { withGrams = it == 0 })
        if (withGrams) {
            val portions = remember(f.name) { FoodPortions.of(f) }
            if (portions.isEmpty()) GramsInput(gramsText, { gramsText = it })
            else PortionOrGramsInput(portions, gramsText, { gramsText = it })
            val p = f.portion(grams)
            NutritionSummary(p.calories, p.protein, p.carbohydrates, p.fats)
        } else {
            Text(
                tr("Le calorie si stimano con una porzione tipica (%d g): circa %s kcal.", MealPlan.typicalGrams(f), lnum(f.portion(MealPlan.typicalGrams(f)).calories)),
                color = UnicumDark.copy(alpha = .65f), style = UnicumType.Detail, lineHeight = 19.sp
            )
        }
        UnicumButton(
            tr("Salva"),
            onClick = { onSave(PlanFood(f, if (withGrams) grams else null)) },
            enabled = !withGrams || grams > 0
        )
        TextButton(onClick = onRemove, modifier = Modifier.fillMaxWidth()) {
            Text(tr("Togli dal piano"), color = DeleteRed, fontWeight = FontWeight.Medium)
        }
    }
}

/** Media della settimana: kcal al giorno nei giorni con un piano, rispetto all'obiettivo. */
@Composable
private fun WeekAverageCard(monday: LocalDate, goal: Int, noWeights: Boolean) {
    val days = DateUtils.weekDays(monday).map { it.toString() }.filter { MealPlan.hasDay(it) }
    val totals = days.map { MealPlan.totals(it) }
    UnicumCard {
        Text(tr("Media della settimana"), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption, fontWeight = FontWeight.Medium)
        if (days.isEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(tr("Nessun giorno in programma. Scegli un giorno o copia una settimana."), color = UnicumDark, style = UnicumType.Detail)
            return@UnicumCard
        }
        if (noWeights) {
            Spacer(Modifier.height(4.dp))
            Text(trp(days.size, "%d giorno su 7 in programma", "%d giorni su 7 in programma"), color = UnicumPrimary, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold)
            return@UnicumCard
        }
        val avg = totals.sumOf { it.kcal } / days.size
        val estimate = totals.any { it.isEstimate }
        Row(verticalAlignment = Alignment.Bottom) {
            Text((if (estimate) "~" else "") + lnum(avg), color = UnicumDark, style = UnicumType.Screen, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            Text(tr("kcal al giorno · obiettivo %s", lnum(goal)), color = UnicumDark.copy(alpha = .55f), style = UnicumType.Detail, modifier = Modifier.padding(bottom = 5.dp))
        }
        Text(trp(days.size, "%d giorno su 7 in programma", "%d giorni su 7 in programma"), color = UnicumPrimary, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold)
    }
}

/** Un giorno nella scheda Settimana: pasti in programma, kcal del piano e, per i giorni passati, quelle mangiate. */
@Composable
private fun WeekDayRow(d: LocalDate, today: LocalDate, eaten: List<Meal>?, noWeights: Boolean, onClick: () -> Unit) {
    val date = d.toString()
    val t = MealPlan.totals(date)
    val meals = MealPlan.TYPES.filter { MealPlan.meal(date, it).isNotEmpty() }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.width(54.dp)) {
            Text(DateUtils.shortLabel(d).substringBefore(" "), color = if (d == today) UnicumPrimary else UnicumDark, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold)
            Text("${d.dayOfMonth}/${d.monthValue}", color = UnicumDark.copy(alpha = .5f), style = UnicumType.Note)
        }
        Column(Modifier.weight(1f)) {
            Text(
                if (meals.isEmpty()) tr("Niente in programma") else meals.joinToString(" · ") { MealPlan.label(it) },
                color = if (meals.isEmpty()) UnicumDark.copy(alpha = .45f) else UnicumDark, style = UnicumType.Caption,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            val ate = eaten.orEmpty().sumOf { it.calories }
            if (!noWeights && !d.isAfter(today) && ate > 0) {
                Text(
                    if (d == today) tr("finora %s kcal", lnum(ate)) else tr("mangiate %s kcal", lnum(ate)),
                    color = UnicumDark.copy(alpha = .5f), style = UnicumType.Note
                )
            }
        }
        if (noWeights && t.foods > 0) {
            Text(trp(t.foods, "%d cibo", "%d cibi"), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail)
        } else if (t.kcal > 0) {
            Text(approx(t) + "${lnum(t.kcal)} kcal", color = UnicumDark, style = UnicumType.Detail, fontWeight = FontWeight.Medium)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = UnicumDark.copy(alpha = .35f), modifier = Modifier.size(20.dp))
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
 * La lista della spesa della settimana: ogni cibo con i grammi in totale (senza pesi: quante volte compare). Si
 * spunta come una lista di cose da fare (preso, o già in casa: le spunte restano, per settimana) e si copia negli
 * appunti solo quello che manca.
 */
@Composable
private fun ShoppingSheet(monday: LocalDate, onDismiss: () -> Unit) {
    val today = DateUtils.today()
    val noWeights = MealPlan.data.noWeights
    // Della settimana in corso contano i giorni da oggi in poi (il resto è già mangiato)
    val days = DateUtils.weekDays(monday).filter { monday != DateUtils.weekStart(today) || !it.isBefore(today) }.map { it.toString() }
    val items = remember(MealPlan.data.days, monday) { MealPlan.shoppingList(days) }
    val done = MealPlan.shoppingDone(monday)
    val (taken, missing) = items.partition { it.name in done }
    val clipboard = LocalClipboardManager.current
    fun line(it: io.github.peol13.unicum.data.ShoppingItem): String = if (noWeights) trp(it.times, "%d volta", "%d volte") else buildString {
        if (it.grams > 0) append(if (it.grams >= 1000) io.github.peol13.unicum.i18n.lfmt("%.1f kg", it.grams / 1000f) else "${it.grams} g")
        if (it.withoutGrams > 0) {
            if (isNotEmpty()) append(" + ")
            append(trp(it.withoutGrams, "%d volta", "%d volte"))
        }
    }
    UnicumSheet(
        onDismiss = onDismiss,
        title = tr("Lista della spesa"),
        subtitle = if (monday == DateUtils.weekStart(today)) tr("Da oggi a domenica") else DateUtils.weekLabel(monday),
        spacing = 4.dp
    ) {
        if (items.isEmpty()) {
            Text(tr("Niente in programma in questi giorni."), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail)
            return@UnicumSheet
        }
        Text(
            tr("Tocca un cibo quando l'hai preso o se ce l'hai già in casa."),
            color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption, lineHeight = 16.sp
        )
        Spacer(Modifier.height(4.dp))
        missing.forEach { item -> ShoppingRow(FoodNames.label(item.name), line(item), checked = false) { MealPlan.toggleShopping(monday, item.name) } }
        if (missing.isEmpty()) {
            Text(tr("Hai già tutto."), color = UnicumPrimary, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 8.dp))
        }
        if (taken.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SheetLabel(tr("Presi o già in casa") + " · ${taken.size}")
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { MealPlan.clearShopping(monday) }) {
                    Text(tr("Togli le spunte"), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail)
                }
            }
            taken.forEach { item -> ShoppingRow(FoodNames.label(item.name), line(item), checked = true) { MealPlan.toggleShopping(monday, item.name) } }
        }
        Spacer(Modifier.height(8.dp))
        if (missing.isNotEmpty()) UnicumButton(
            if (taken.isEmpty()) tr("Copia la lista") else tr("Copia quello che manca"),
            onClick = {
                clipboard.setText(AnnotatedString(missing.joinToString("\n") { "• " + FoodNames.label(it.name) + line(it).let { l -> if (l.isEmpty()) "" else " — $l" } }))
                onDismiss()
            }
        )
    }
}

/** Una riga della lista della spesa: cerchio da spuntare, nome e quantità; spuntata = barrata e più chiara. */
@Composable
private fun ShoppingRow(name: String, amount: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onToggle).padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            if (checked) tr("Preso") else tr("Da prendere"),
            tint = if (checked) UnicumPrimary else UnicumDark.copy(alpha = .4f), modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(10.dp))
        val alpha = if (checked) .45f else 1f
        Text(
            name, color = UnicumDark.copy(alpha = alpha), style = UnicumType.Body, modifier = Modifier.weight(1f),
            textDecoration = if (checked) TextDecoration.LineThrough else null
        )
        Text(amount, color = UnicumDark.copy(alpha = .6f * alpha), style = UnicumType.Detail, textAlign = TextAlign.End)
    }
}

/**
 * La prima volta: cos'è il piano e come si aggiungono i cibi ("Con le quantità" o "Solo i cibi"); in alternativa si
 * parte da quello che hai mangiato la settimana scorsa.
 */
@Composable
private fun PlanIntroSheet(monday: LocalDate, onDone: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var withQuantities by remember { mutableStateOf(true) }
    UnicumSheet(
        onDismiss = { MealPlan.finishIntro(); onDone() },
        title = tr("Programma i pasti della settimana"),
        subtitle = tr("Scrivi cosa mangerai: vedi le calorie di ogni giorno e, quando registri un pasto, lo prendi dal piano con un tocco.")
    ) {
        SheetLabel(tr("Come vuoi aggiungere i cibi?"))
        IntroChoice(tr("Con i pesi"), tr("Grammi o porzioni: vedi le calorie di ogni giorno."), withQuantities) { withQuantities = true }
        IntroChoice(tr("Senza pesi"), tr("Più veloce: scrivi solo i cibi, senza grammi né calorie."), !withQuantities) { withQuantities = false }
        Text(tr("Puoi cambiarlo quando vuoi nella scheda Settimana."), color = UnicumDark.copy(alpha = .5f), style = UnicumType.Note)
        UnicumButton(tr("Inizia"), onClick = { MealPlan.setWithQuantities(withQuantities); onDone() })
        TextButton(onClick = {
            scope.launch {
                copyEatenWeek(context, monday.minusDays(7), monday)
                MealPlan.setWithQuantities(withQuantities)
                onDone()
            }
        }, modifier = Modifier.fillMaxWidth()) {
            Text(tr("Copia quello che ho mangiato la settimana scorsa"), color = UnicumPrimary, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun IntroChoice(title: String, text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (selected) UnicumPrimary.copy(alpha = .10f) else UnicumSurface)
            .border(if (selected) 2.dp else 1.dp, if (selected) UnicumPrimary else UnicumAccent.copy(alpha = .6f), shape)
            .clickable(onClick = onClick).padding(14.dp)
    ) {
        Text(title, color = UnicumDark, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold)
        Text(text, color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption)
    }
}
