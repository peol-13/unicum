package io.github.peol13.unicum.ui.components

import io.github.peol13.unicum.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumOnPrimary
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.peol13.unicum.UnicumAppState
import io.github.peol13.unicum.data.Activity
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumSurface
import io.github.peol13.unicum.ui.theme.UnicumType

/** Menu del + aperto: [UnicumScreen] stende un velo sul contenuto, così le voci non si confondono col testo sotto. */
object FabMenu {
    var open by mutableStateOf(false)
}

/**
 * Pulsante + che apre un piccolo menu: aggiungi un pasto o un allenamento; con [onAddMealAi] (Home, con Unica) anche
 * "Aggiungi pasto con AI". La pillola "chatta con Unica" che gli stava accanto nella Home è stata tolta l'8/12/2026
 * (richiesta dell'utente): la chat si apre dal segno di Unica al centro della barra in basso.
 */
@Composable
fun AddFabMenu(onAddMeal: () -> Unit, onAddActivity: () -> Unit, onAddMealAi: (() -> Unit)? = null) {
    var open by FabMenu::open
    // Si chiude da solo lasciando la schermata, e con Indietro
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { FabMenu.open = false } }
    androidx.activity.compose.BackHandler(enabled = open) { open = false }
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (open) {
            AddMenuItem(Icons.Rounded.Restaurant, tr("Aggiungi pasto")) {
                open = false
                onAddMeal()
            }
            if (onAddMealAi != null) AddMenuItem(AiPhotoIcon, tr("Aggiungi pasto con AI")) {
                open = false
                onAddMealAi()
            }
            AddMenuItem(Icons.Rounded.FitnessCenter, tr("Aggiungi allenamento")) {
                open = false
                onAddActivity()
            }
        }
        UnicumFab(onClick = { open = !open }, expanded = open)
    }
}

@Composable
private fun AddMenuItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .shadow(4.dp, RoundedCornerShape(50))
            .clip(RoundedCornerShape(50))
            .background(UnicumSurface)
            .clickable { onClick() }
            .padding(start = 8.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconBadge(icon)
        Spacer(Modifier.width(10.dp))
        Text(label, color = UnicumDark, style = UnicumType.Body, fontWeight = FontWeight.Medium)
    }
}

/** Quale dialog di inserimento è aperto (pasto o allenamento) per il giorno selezionato. */
class AddEntryState {
    var mealOpen by mutableStateOf(false)
        private set
    /** Tipo di pasto proposto; null = lo sceglie il dialog in base all'ora. */
    var mealType by mutableStateOf<String?>(null)
        private set
    /** Pasto da una foto con Unica: il dialog apre subito la finestra della foto. */
    var mealAi by mutableStateOf(false)
        private set
    var activityOpen by mutableStateOf(false)
        private set

    fun addMeal(type: String? = null, ai: Boolean = false) {
        mealType = type
        mealAi = ai
        mealOpen = true
    }

    fun addActivity() {
        activityOpen = true
    }

    fun close() {
        mealOpen = false
        activityOpen = false
    }
}

@Composable
fun rememberAddEntryState() = remember { AddEntryState() }

/** I dialog per registrare pasti e allenamenti, condivisi da Home, Diario e pagine di dettaglio. */
@Composable
fun AddEntryDialogs(state: AddEntryState) {
    val context = LocalContext.current
    if (state.mealOpen) {
        AddMealDialog(
            initialMealType = state.mealType,
            aiPhoto = state.mealAi,
            onDismiss = state::close,
            onConfirmMeals = {
                UnicumAppState.addMeals(context, it)
                state.close()
            }
        )
    }
    if (state.activityOpen) {
        AddActivityDialog(
            onDismiss = state::close,
            onConfirm = { type, minutes, kcal, start ->
                UnicumAppState.addActivity(context, Activity(type, minutes, kcal, startMinute = start))
                state.close()
            }
        )
    }
}
