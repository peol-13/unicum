package io.github.peol13.unicum.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.peol13.unicum.UnicumAppState
import io.github.peol13.unicum.data.DateUtils
import io.github.peol13.unicum.data.DiaryColorMode
import io.github.peol13.unicum.data.DiaryDay
import io.github.peol13.unicum.data.DiaryMonth
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.ui.Route
import io.github.peol13.unicum.ui.components.AddEntryDialogs
import io.github.peol13.unicum.ui.components.AddFabMenu
import io.github.peol13.unicum.ui.components.ScreenTitle
import io.github.peol13.unicum.ui.components.UnicumScreen
import io.github.peol13.unicum.ui.components.pageSwipe
import io.github.peol13.unicum.ui.components.rememberAddEntryState
import java.time.YearMonth

/**
 * Diario: in alto il calendario del mese (giorni colorati per calorie, sonno o prontezza, puntino = allenamento),
 * sotto la linea del giorno scelto (notte, pasti, bevande, allenamenti in ordine di orario).
 * Il dettaglio di calorie, attività e sonno sta nelle pagine aperte dai numeri e dalle voci della linea.
 */
@Composable
fun DiarioScreen(onNavigate: (Route) -> Unit) {
    val context = LocalContext.current
    val selected = DateUtils.parse(UnicumAppState.selectedDate)

    val adding = rememberAddEntryState()
    AddEntryDialogs(adding)
    var addingDrink by remember { mutableStateOf(false) }
    if (addingDrink) AddDrinkDialog(onDismiss = { addingDrink = false })

    // Il mese mostrato segue il giorno scelto (anche scorrendo i giorni), ma si può sfogliare a parte
    var month by remember { mutableStateOf(YearMonth.from(selected)) }
    LaunchedEffect(selected) { month = YearMonth.from(selected) }
    var modeIndex by rememberSaveable { mutableIntStateOf(DiaryColorMode.CALORIE.ordinal) }

    // Ricaricato quando cambiano il mese o i dati (un pasto aggiunto, una sincronizzazione)
    val loaded by produceState<List<DiaryDay>?>(null, month, UnicumAppState.dayData, UnicumAppState.health) {
        value = DiaryMonth.load(context, month)
    }
    // Finché il mese nuovo non è pronto, niente colori del mese prima
    val days = loaded?.takeIf { it.firstOrNull()?.date?.let(YearMonth::from) == month }

    UnicumScreen(
        selectedItem = Route.Diario,
        onNavigate = onNavigate,
        floatingActionButton = {
            AddFabMenu(onAddMeal = { adding.addMeal() }, onAddActivity = adding::addActivity)
        }
    ) {
        ScreenTitle(tr("Diario"), tr("Il mese e le tue giornate")) { io.github.peol13.unicum.ui.components.ProfileAvatar() }
        Spacer(Modifier.height(12.dp))

        DiaryCalendar(
            month = month,
            onMonth = { month = it },
            // Ciclo spento nel frattempo: si torna alle calorie
            mode = DiaryColorMode.entries[modeIndex].takeIf { it != DiaryColorMode.CICLO || io.github.peol13.unicum.data.CycleStore.enabled }
                ?: DiaryColorMode.CALORIE,
            onMode = { modeIndex = it.ordinal },
            days = days,
            selected = selected,
            onSelect = { UnicumAppState.selectDay(context, it.toString()) }
        )
        Spacer(Modifier.height(20.dp))

        // Swipe sulla linea = giorno prima o dopo (sul calendario cambia il mese)
        Column(Modifier.fillMaxWidth().pageSwipe { UnicumAppState.shiftDay(context, it) }) {
            DayTimeline(onNavigate = onNavigate, adding = adding, onAddDrink = { addingDrink = true })
        }
    }
}
