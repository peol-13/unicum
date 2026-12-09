package io.github.peol13.unicum.ui.screens

import io.github.peol13.unicum.i18n.tr

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EditCalendar
import androidx.compose.material.icons.rounded.Female
import androidx.compose.material.icons.rounded.Male
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ViewKanban
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.peol13.unicum.data.ActivityLevel
import io.github.peol13.unicum.data.DashboardMode
import io.github.peol13.unicum.data.LocalPlan
import io.github.peol13.unicum.data.NotionPlan
import io.github.peol13.unicum.data.UserSettings
import io.github.peol13.unicum.data.UsageStats
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Lock
import io.github.peol13.unicum.ui.components.EstimatedNumberField
import io.github.peol13.unicum.ui.components.ExpandRow
import io.github.peol13.unicum.ui.components.PersonalFormState
import io.github.peol13.unicum.ui.components.ThinProgress
import io.github.peol13.unicum.ui.components.UnicumButton
import io.github.peol13.unicum.ui.components.UnicumNumberField
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumBackground
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumSurface
import io.github.peol13.unicum.ui.theme.UnicumType
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material.icons.rounded.Language
import androidx.compose.ui.platform.LocalContext
import io.github.peol13.unicum.UnicumAppState
import io.github.peol13.unicum.data.MealReminders
import io.github.peol13.unicum.i18n.AppLanguage
import io.github.peol13.unicum.i18n.I18n
import io.github.peol13.unicum.ui.components.UnicumChip
import androidx.compose.runtime.remember

/** Da dove arriva il programma di allenamento, scelto al primo avvio. */
private enum class PlanChoice { NOTION, PDF, NONE }

/**
 * Le risposte del primo avvio: stanno fuori dalla composizione così non si perdono se Android ricrea la
 * schermata (rotazione del tablet, tema del telefono). Si salvano tutte insieme all'ultimo passo.
 */
private object SetupDraft {
    val form by lazy { PersonalFormState() }
    var mode by mutableStateOf(DashboardMode.NUTRIZIONE)
    var plan by mutableStateOf<PlanChoice?>(null)
    var macrosOpen by mutableStateOf(false)
    /** Il sesso va scelto: nessuna risposta già segnata, così non si va avanti per sbaglio con quella sbagliata. */
    var sexChosen by mutableStateOf(false)
    /** Statistiche dettagliate: null = non ancora scelto (serve per andare avanti). Si salvano all'ultimo passo. */
    var statsChoice by mutableStateOf<Boolean?>(null)
    /**
     * Il passo a cui si è arrivati: qui con le risposte, non in `rememberSaveable`. Se Android chiude l'app in secondo
     * piano (es. mentre si concedono i permessi di Health Connect) il passo salvato tornava ma le risposte no: si
     * ripartiva a metà con età, peso e altezza di partenza, e alla fine si salvavano quelli. Ora si riparte dall'inizio.
     */
    var index by mutableIntStateOf(0)
    var forward by mutableStateOf(true)
}

/** I passi del primo avvio, uno per schermata; [PLAN_SETUP] c'è solo se si sceglie Notion o PDF. */
private enum class Step { WELCOME, SEX, AGE, WEIGHT, HEIGHT, ACTIVITY, GOAL, NEEDS, HOME, HEALTH, PLAN, PLAN_SETUP, STATS, DONE }

/**
 * Primo avvio, in stile app moderna: una domanda per schermata (sesso, età, peso, altezza, attività, obiettivo),
 * poi il fabbisogno calcolato (modificabile), la schermata principale e il programma di corsa (Notion, PDF o
 * nessuno). Alla fine si salva tutto e si apre l'app. Tutto resta modificabile dal Profilo.
 */
@Composable
fun SetupScreen(onDone: () -> Unit) {
    val form = SetupDraft.form
    var index by SetupDraft::index
    var forward by SetupDraft::forward
    val steps = Step.entries.filter { it != Step.PLAN_SETUP || SetupDraft.plan == PlanChoice.NOTION || SetupDraft.plan == PlanChoice.PDF }
    val step = steps[index.coerceIn(0, steps.lastIndex)]
    // Conteggio anonimo: fin dove arriva la configurazione iniziale (solo il passo, mai le risposte)
    androidx.compose.runtime.LaunchedEffect(step) {
        io.github.peol13.unicum.data.AnonCount.event("/setup/" + step.ordinal.toString().padStart(2, '0') + "-" + step.name.lowercase().replace('_', '-'))
    }

    fun go(delta: Int) {
        forward = delta > 0
        index = (index + delta).coerceIn(0, steps.lastIndex)
    }

    fun finish() {
        io.github.peol13.unicum.data.AnonCount.event("/setup/completata")
        form.save()
        SetupDraft.statsChoice?.let { UsageStats.choose(it) }
        UserSettings.chooseDashboardMode(SetupDraft.mode)
        UserSettings.completeOnboarding()
        // Chi installa adesso non deve vedere le novità della versione che ha appena installato: solo chi aggiorna
        UserSettings.markWhatsNewSeen(io.github.peol13.unicum.data.WhatsNew.core(io.github.peol13.unicum.BuildConfig.VERSION_NAME))
        UnicumAppState.markOnboardedNow()
        // Subito dopo, la guida rapida alle funzioni principali (una volta; si riapre dal Profilo)
        UserSettings.requestTour()
        onDone()
    }

    // Promemoria dei pasti e avviso sul recupero: su Android 13+ il permesso delle notifiche si chiede qui,
    // alla fine, dopo averlo spiegato nel riepilogo (prima compariva sopra il benvenuto)
    val context = LocalContext.current
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) MealReminders.scheduleAll(context.applicationContext)
        finish()
    }
    fun finishAskingNotifications() {
        if (needsNotificationPermission(context)) {
            UserSettings.markNotificationPromptDone()
            notificationLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else finish()
    }

    BackHandler(enabled = index > 0) { go(-1) }

    val canContinue = when (step) {
        Step.AGE -> form.ageValue in 14..100
        Step.WEIGHT -> form.weightValue in 30..250
        Step.HEIGHT -> form.heightValue in 120..230
        Step.GOAL -> form.deficitValue != null
        Step.NEEDS -> form.isValid
        Step.PLAN -> SetupDraft.plan != null
        Step.SEX -> SetupDraft.sexChosen
        Step.STATS -> SetupDraft.statsChoice != null
        else -> true
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(UnicumBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // In alto: indietro e avanzamento (non nel benvenuto)
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (index > 0) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable { go(-1) },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Indietro"), tint = UnicumDark) }
                Spacer(Modifier.width(8.dp))
                ThinProgress(index / steps.lastIndex.toFloat(), Modifier.weight(1f).padding(end = 12.dp))
            }
        }

        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val dir = if (forward) 1 else -1
                (slideInHorizontally(tween(320)) { it / 5 * dir } + fadeIn(tween(320))) togetherWith
                    (slideOutHorizontally(tween(250)) { -it / 5 * dir } + fadeOut(tween(200)))
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "passo"
        ) { s ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 8.dp)
                ) {
                    StepContent(s, form)
                }
            }
        }

        Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                UnicumButton(
                    text = when (step) {
                        Step.WELCOME -> tr("Iniziamo")
                        Step.PLAN_SETUP -> tr("Continua")
                        Step.DONE -> tr("Apri UNICUM")
                        else -> tr("Avanti")
                    },
                    enabled = canContinue,
                    onClick = { if (step == Step.DONE) finishAskingNotifications() else go(1) }
                )
                if (step == Step.PLAN_SETUP || step == Step.HEALTH) {
                    Text(
                        if (step == Step.HEALTH) tr("Puoi farlo anche dopo dal Profilo.")
                        else tr("Puoi anche farlo dopo da Profilo → Programma di allenamento."),
                        color = UnicumDark.copy(alpha = .5f), style = UnicumType.Note, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StepContent(step: Step, form: PersonalFormState) {
    when (step) {
        Step.WELCOME -> Welcome()

        Step.SEX -> {
            Question(tr("Partiamo da te"), tr("Serve a stimare quante calorie consumi a riposo."))
            BigOption(Icons.Rounded.Male, tr("Uomo"), null, SetupDraft.sexChosen && form.male) {
                form.male = true; SetupDraft.sexChosen = true
            }
            Spacer(Modifier.height(10.dp))
            BigOption(Icons.Rounded.Female, tr("Donna"), null, SetupDraft.sexChosen && !form.male) {
                form.male = false; SetupDraft.sexChosen = true
            }
        }

        Step.AGE -> {
            Question(tr("Quanti anni hai?"), null)
            BigNumberInput(form.age, tr("anni"), 14..100, 1) { form.age = it }
        }

        Step.WEIGHT -> {
            Question(tr("Quanto pesi?"), tr("Puoi aggiornarlo quando vuoi: se hai una bilancia collegata arriva da sola."))
            val imperial = io.github.peol13.unicum.data.Units.imperial
            var text by remember(imperial) { mutableStateOf(form.weight.toIntOrNull()?.let { io.github.peol13.unicum.data.Units.weightField(it, imperial).toString() } ?: form.weight) }
            BigNumberInput(text, io.github.peol13.unicum.data.Units.weightUnit(imperial), if (imperial) 66..551 else 30..250, 1) {
                text = it
                form.weight = it.toIntOrNull()?.let { v -> io.github.peol13.unicum.data.Units.weightFromField(v, imperial).toString() } ?: it
            }
        }

        Step.HEIGHT -> {
            Question(tr("Quanto sei alto?"), null)
            val imperial = io.github.peol13.unicum.data.Units.imperial
            var text by remember(imperial) { mutableStateOf(form.height.toIntOrNull()?.let { io.github.peol13.unicum.data.Units.heightField(it, imperial).toString() } ?: form.height) }
            BigNumberInput(text, io.github.peol13.unicum.data.Units.heightUnit(imperial), if (imperial) 47..91 else 120..230, 1) {
                text = it
                form.height = it.toIntOrNull()?.let { v -> io.github.peol13.unicum.data.Units.heightFromField(v, imperial).toString() } ?: it
            }
            if (imperial) form.height.toIntOrNull()?.let {
                Text(
                    io.github.peol13.unicum.data.Units.height(it), color = UnicumDark.copy(alpha = .55f), style = UnicumType.Heading,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
            }
        }

        Step.ACTIVITY -> {
            Question(tr("Quanto ti muovi di solito?"), tr("Serve solo a stimare l'obiettivo calorico: il movimento di ogni giorno lo conta l'app."))
            ActivityLevel.entries.forEach { level ->
                BigOption(null, level.label, level.description, form.activityLevel == level) { form.activityLevel = level }
                Spacer(Modifier.height(10.dp))
            }
        }

        Step.GOAL -> {
            Question(tr("Qual è il tuo obiettivo?"), tr("Con un deficit mangi meno di quanto consumi, con un surplus di più."))
            val presets = listOf(
                Triple(tr("Dimagrire"), tr("Deficit di 500 kcal al giorno (circa ½ kg a settimana)"), 500),
                Triple(tr("Dimagrire con calma"), tr("Deficit di 250 kcal al giorno"), 250),
                Triple(tr("Mantenere il peso"), tr("Nessun deficit"), 0),
                Triple(tr("Prendere peso con calma"), tr("Surplus di 250 kcal al giorno"), -250),
                Triple(tr("Prendere peso"), tr("Surplus di 500 kcal al giorno (circa ½ kg a settimana)"), -500)
            )
            presets.forEach { (title, desc, kcal) ->
                BigOption(null, title, desc, form.deficitValue == kcal) { form.chooseGoal(kcal) }
                Spacer(Modifier.height(10.dp))
            }
            Spacer(Modifier.height(6.dp))
            UnicumNumberField(if (form.gaining) tr("Oppure scrivi il surplus") else tr("Oppure scrivi il deficit"), form.deficit, "kcal") { form.deficit = it }
        }

        Step.NEEDS -> {
            Question(tr("Il tuo fabbisogno"), tr("Calcolato dai tuoi dati. Se conosci i valori veri, scrivili."))
            Text(tr("Metabolismo basale"), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.SemiBold)
            Text(tr("Le calorie che consumi a riposo in un giorno."), color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption)
            Spacer(Modifier.height(8.dp))
            EstimatedNumberField(
                tr("Metabolismo basale"), "kcal", form.bmrEstimate, form.bmr,
                tr("Formula di Mifflin-St Jeor da sesso, età, peso e altezza.")
            )
            Spacer(Modifier.height(18.dp))
            Text(tr("Obiettivo calorico"), color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.SemiBold)
            Text(
                if (form.gaining) tr("Le calorie da mangiare ogni giorno. È fisso: l'attività fisica non lo aumenta.")
                else tr("Le calorie da mangiare ogni giorno. È fisso: l'attività aumenta solo il deficit."),
                color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption
            )
            Spacer(Modifier.height(8.dp))
            EstimatedNumberField(
                tr("Obiettivo calorico"), "kcal", form.intakeEstimate, form.intake,
                if (form.gaining) tr("Metabolismo basale × livello di attività + surplus.")
                else tr("Metabolismo basale × livello di attività − deficit.")
            )
            ExpandRow(
                SetupDraft.macrosOpen,
                tr("Macro: proteine %s%% · carboidrati %s%% · grassi %s%%", form.proteinPct, form.carbsPct, form.fatsPct),
                { SetupDraft.macrosOpen = !SetupDraft.macrosOpen }
            )
            if (SetupDraft.macrosOpen || form.pctSum != 100) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UnicumNumberField(tr("Proteine"), form.proteinPct, "%", Modifier.weight(1f)) { form.proteinPct = it.take(3) }
                    UnicumNumberField(tr("Carbo"), form.carbsPct, "%", Modifier.weight(1f)) { form.carbsPct = it.take(3) }
                    UnicumNumberField(tr("Grassi"), form.fatsPct, "%", Modifier.weight(1f)) { form.fatsPct = it.take(3) }
                }
                if (form.pctSum != 100) {
                    Text(
                        tr("Il totale è %d%%: deve essere 100%%.", form.pctSum),
                        color = io.github.peol13.unicum.ui.components.DeleteRed, style = UnicumType.Caption,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        }

        Step.HOME -> {
            Question(tr("Cosa vuoi vedere per primo?"), tr("La schermata principale. Puoi riordinare le card quando vuoi."))
            DashboardMode.entries.forEach { m ->
                val icon = when (m) {
                    DashboardMode.NUTRIZIONE -> Icons.Rounded.Restaurant
                    DashboardMode.ATTIVITA -> Icons.AutoMirrored.Rounded.DirectionsRun
                    DashboardMode.RECUPERO -> Icons.Rounded.Bedtime
                }
                BigOption(icon, m.label, m.description, SetupDraft.mode == m) { SetupDraft.mode = m }
                Spacer(Modifier.height(10.dp))
            }
        }

        Step.HEALTH -> {
            Question(
                tr("Collega le tue app"),
                tr("Passi, allenamenti, sonno, HRV e peso arrivano da orologio, anello e bilancia tramite Health Connect. UNICUM li legge soltanto: non scrive niente, tranne i pasti che registri.")
            )
            HealthConnectCard()
        }

        Step.PLAN -> {
            Question(tr("Hai un programma di allenamento?"), tr("Le sedute compaiono in Allenamenti → Programma e gli allenamenti fatti si riconoscono dal giorno e dallo sport."))
            BigOption(Icons.Rounded.ViewKanban, tr("Da Notion"), tr("Leggo il tuo database del programma"),
                SetupDraft.plan == PlanChoice.NOTION) { SetupDraft.plan = PlanChoice.NOTION }
            Spacer(Modifier.height(10.dp))
            BigOption(Icons.Rounded.Description, tr("Da un PDF"), tr("Importo le sedute dal file del tuo allenatore o di un'app"),
                SetupDraft.plan == PlanChoice.PDF) { SetupDraft.plan = PlanChoice.PDF }
            Spacer(Modifier.height(10.dp))
            BigOption(Icons.Rounded.EditCalendar, tr("Nessuno per ora"), tr("Potrai scrivere a mano le prossime sedute in Allenamenti → Programma"),
                SetupDraft.plan == PlanChoice.NONE) { SetupDraft.plan = PlanChoice.NONE }
        }

        Step.PLAN_SETUP -> when (SetupDraft.plan) {
            PlanChoice.NOTION -> {
                Question(tr("Collega Notion"), null)
                NotionPage()
            }
            else -> {
                Question(tr("Importa il programma"), tr("Scegli il PDF: controlli le sedute trovate e le salvi."))
                LocalPlanPage()
            }
        }

        Step.STATS -> {
            Question(
                tr("Ci aiuti a migliorare UNICUM?"),
                tr("Puoi mandare statistiche anonime su come usi l'app. Scegli quello che preferisci: la scelta resta modificabile dal Profilo.")
            )
            BigOption(Icons.Rounded.BarChart, tr("Sì, invia"),
                tr("Quali schermate apri, versione, collegamenti usati. Con un codice casuale per installazione, mai dati di salute, pasti o allenamenti."),
                SetupDraft.statsChoice == true) { SetupDraft.statsChoice = true }
            Spacer(Modifier.height(10.dp))
            BigOption(Icons.Rounded.Lock, tr("No, grazie"),
                tr("Nessun problema: l'app funziona allo stesso modo."),
                SetupDraft.statsChoice == false) { SetupDraft.statsChoice = false }
        }

        Step.DONE -> Done(form)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Welcome() {
    Spacer(Modifier.height(32.dp))
    Box(
        Modifier.size(88.dp).clip(CircleShape).background(UnicumAccent.copy(alpha = .35f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.AutoMirrored.Rounded.DirectionsRun, null, tint = UnicumPrimary, modifier = Modifier.size(44.dp))
    }
    Spacer(Modifier.height(24.dp))
    Text(tr("Benvenuto in UNICUM"), color = UnicumDark, style = UnicumType.Screen, fontWeight = FontWeight.SemiBold)
    Text("Your health. Unified.", color = UnicumDark.copy(alpha = .55f), style = UnicumType.Heading, fontWeight = FontWeight.Light)
    Spacer(Modifier.height(28.dp))
    listOf(
        Icons.Rounded.Restaurant to tr("Alimentazione: calorie, macro e deficit della giornata"),
        Icons.AutoMirrored.Rounded.DirectionsRun to tr("Allenamenti e corse da Health Connect, con il tuo programma"),
        Icons.Rounded.Bedtime to tr("Sonno e recupero da anello e orologio")
    ).forEach { (icon, text) ->
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(UnicumSurface),
                contentAlignment = Alignment.Center
            ) { Icon(icon, null, tint = UnicumPrimary, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(14.dp))
            Text(text, color = UnicumDark.copy(alpha = .8f), style = UnicumType.Body, lineHeight = 20.sp)
        }
    }
    Spacer(Modifier.height(20.dp))
    Text(
        tr("Qualche domanda per partire: ci vuole un minuto e puoi cambiare tutto dal Profilo. I tuoi dati restano sul telefono."),
        color = UnicumDark.copy(alpha = .55f), style = UnicumType.Detail, lineHeight = 19.sp
    )
    // La lingua si sceglie subito, prima delle domande
    Spacer(Modifier.height(24.dp))
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Language, null, tint = UnicumPrimary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(tr("Lingua"), color = UnicumDark, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold)
    }
    Spacer(Modifier.height(8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AppLanguage.entries.forEach { lang ->
            UnicumChip(lang.nativeName, I18n.language == lang, { I18n.choose(context, lang.code) }, compact = true)
        }
    }
    Spacer(Modifier.height(14.dp))
    Text(tr("Unità di misura"), color = UnicumDark, style = UnicumType.Detail, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        io.github.peol13.unicum.data.UnitSystem.entries.forEach { s ->
            UnicumChip(s.label, UserSettings.unitSystem == s, { UserSettings.chooseUnitSystem(s) }, compact = true)
        }
    }
}

@Composable
private fun Done(form: PersonalFormState) {
    Spacer(Modifier.height(32.dp))
    Box(
        Modifier.size(88.dp).clip(CircleShape).background(UnicumPrimary.copy(alpha = .15f)),
        contentAlignment = Alignment.Center
    ) { Icon(Icons.Rounded.Check, null, tint = UnicumPrimary, modifier = Modifier.size(44.dp)) }
    Spacer(Modifier.height(24.dp))
    Text(tr("Tutto pronto"), color = UnicumDark, style = UnicumType.Screen, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(16.dp))
    val plan = when {
        NotionPlan.connected -> tr("Programma da Notion collegato")
        !LocalPlan.isEmpty -> tr("Programma nell'app: %d sedute", LocalPlan.runs.size)
        else -> tr("Nessun programma: le sedute future si aggiungono in Allenamenti → Programma")
    }
    listOfNotNull(
        form.intakeToSave?.let { tr("Obiettivo: %,d kcal al giorno", it) },
        form.deficitValue?.let {
            when {
                it > 0 -> tr("Deficit previsto: %,d kcal", it)
                it < 0 -> tr("Surplus previsto: %,d kcal", -it)
                else -> tr("Obiettivo: mantenere il peso")
            }
        },
        tr("Schermata principale: %s", SetupDraft.mode.label),
        plan
    ).forEach {
        Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.Check, null, tint = UnicumPrimary, modifier = Modifier.size(18.dp).padding(top = 2.dp))
            Spacer(Modifier.width(10.dp))
            Text(it, color = UnicumDark.copy(alpha = .8f), style = UnicumType.Body, lineHeight = 20.sp)
        }
    }
    Spacer(Modifier.height(18.dp))
    val context = LocalContext.current
    Text(
        listOfNotNull(
            if (UserSettings.lastSyncMillis == 0L) tr("Health Connect si collega quando vuoi dal Profilo.") else null,
            if (needsNotificationPermission(context))
                tr("Android ti chiederà il permesso delle notifiche: servono ai promemoria dei pasti e all'avviso sul recupero.")
            else null
        ).joinToString(" "),
        color = UnicumDark.copy(alpha = .55f), style = UnicumType.Detail, lineHeight = 19.sp
    )
}

/** Su Android 13+ le notifiche vanno chieste, una volta sola, se non sono già concesse. */
private fun needsNotificationPermission(context: android.content.Context): Boolean =
    android.os.Build.VERSION.SDK_INT >= 33 && UserSettings.needsNotificationPrompt &&
        androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
        android.content.pm.PackageManager.PERMISSION_GRANTED

/** Titolo grande della domanda e, sotto, una spiegazione breve. */
@Composable
private fun Question(title: String, hint: String?) {
    Spacer(Modifier.height(12.dp))
    Text(title, color = UnicumDark, style = UnicumType.Screen, fontWeight = FontWeight.SemiBold, lineHeight = 36.sp)
    if (hint != null) {
        Spacer(Modifier.height(6.dp))
        Text(hint, color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail, lineHeight = 19.sp)
    }
    Spacer(Modifier.height(24.dp))
}

/** Una risposta a scelta, grande e toccabile: icona facoltativa, titolo, descrizione, segno di spunta se scelta. */
@Composable
private fun BigOption(icon: ImageVector?, title: String, description: String?, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) UnicumPrimary.copy(alpha = .10f) else UnicumSurface)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) UnicumPrimary else UnicumAccent.copy(alpha = .5f), shape)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Box(
                Modifier.size(42.dp).clip(CircleShape).background(UnicumAccent.copy(alpha = .35f)),
                contentAlignment = Alignment.Center
            ) { Icon(icon, null, tint = UnicumPrimary, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = UnicumDark, style = UnicumType.Card, fontWeight = FontWeight.SemiBold)
            if (description != null) {
                Text(description, color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption, lineHeight = 16.sp)
            }
        }
        if (selected) Icon(Icons.Rounded.Check, tr("Scelta"), tint = UnicumPrimary, modifier = Modifier.size(22.dp))
    }
}

/** Numero grande al centro, scrivibile, con − e + ai lati; [range] = valori accettati (fuori resta rosso). */
@Composable
private fun BigNumberInput(value: String, unit: String, range: IntRange, step: Int, onChange: (String) -> Unit) {
    val n = value.toIntOrNull()
    val ok = n != null && n in range
    Row(Modifier.fillMaxWidth().padding(top = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        StepButton(Icons.Rounded.Remove, tr("Meno")) { onChange(((n ?: range.first) - step).coerceIn(range).toString()) }
        Spacer(Modifier.width(20.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BasicTextField(
                value = value,
                onValueChange = { onChange(it.filter(Char::isDigit).take(3)) },
                singleLine = true,
                textStyle = UnicumType.Display.copy(
                    color = if (ok || value.isEmpty()) UnicumDark else io.github.peol13.unicum.ui.components.DeleteRed,
                    textAlign = TextAlign.Center, fontWeight = FontWeight.Medium
                ),
                cursorBrush = SolidColor(UnicumPrimary),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(150.dp)
            )
            // Linea sotto il numero: si capisce che si può toccare e scrivere
            Box(Modifier.width(110.dp).height(2.dp).clip(RoundedCornerShape(1.dp)).background(UnicumPrimary.copy(alpha = .45f)))
            Spacer(Modifier.height(4.dp))
            Text(unit, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Heading)
        }
        Spacer(Modifier.width(20.dp))
        StepButton(Icons.Rounded.Add, tr("Più")) { onChange(((n ?: range.first) + step).coerceIn(range).toString()) }
    }
    Text(
        tr("Tocca il numero per scriverlo, o usa − e +."),
        color = UnicumDark.copy(alpha = .45f), style = UnicumType.Caption, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
    )
    if (!ok && value.isNotEmpty()) {
        Text(
            tr("Valore tra %d e %d %s.", range.first, range.last, unit),
            color = io.github.peol13.unicum.ui.components.DeleteRed, style = UnicumType.Caption, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
        )
    }
}

@Composable
private fun StepButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(56.dp).clip(CircleShape).background(UnicumSurface)
            .border(1.dp, UnicumAccent.copy(alpha = .5f), CircleShape).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) { Icon(icon, description, tint = UnicumPrimary, modifier = Modifier.size(26.dp)) }
}
