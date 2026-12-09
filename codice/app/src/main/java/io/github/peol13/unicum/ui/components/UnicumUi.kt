package io.github.peol13.unicum.ui.components

import io.github.peol13.unicum.data.DayEnergy
import io.github.peol13.unicum.i18n.tr

import io.github.peol13.unicum.ui.Route

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import io.github.peol13.unicum.ui.theme.UnicumTrack
import io.github.peol13.unicum.ui.theme.UnicumOnPrimary
import io.github.peol13.unicum.ui.theme.UnicumSurface
import io.github.peol13.unicum.ui.theme.BrandPrimary
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.Person
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumBackground
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumSecondary
import io.github.peol13.unicum.ui.theme.UnicumType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription

/*
 * Componenti condivisi: tutte le schermate li usano così card, titoli, pulsanti e
 * indicatori hanno lo stesso aspetto (card panna/bianche arrotondate, bordo discreto,
 * icone lineari arrotondate, teal come unico colore d'azione).
 */

val UnicumCardShape = RoundedCornerShape(22.dp)

// Colori della linea del deficit calorico
val DeficitGreen = Color(0xFF27C978)
val DeficitYellow = Color(0xFFF2C94C)
val DeficitRed = Color(0xFFE85D5D)

/** Rosso tenue per eliminare e per gli errori nei moduli. */
val DeleteRed = Color(0xFFC25555)

val UnicumGradient: Brush
    get() = Brush.linearGradient(listOf(BrandPrimary, Color(0xFF0A7C86)))

// ------------------------------------------------------------------
// Vibrazione
// ------------------------------------------------------------------

/**
 * Vibrazione leggera: [tick] per i piccoli passi (− / +, segmenti, cambio giorno), [confirm] quando
 * si salva qualcosa. Usa il feedback di sistema, che rispetta l'impostazione "vibrazione al tocco".
 */
class Haptics(private val view: View) {
    fun tick() {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun confirm() {
        view.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
        )
    }
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view) }
}

// ------------------------------------------------------------------
// Struttura schermata
// ------------------------------------------------------------------

/** Quanto si aspetta che i dati di una pagina tornata arrivino prima di rinunciare a ritrovare la posizione. */
private const val KEEP_SCROLL_WAIT_MS = 2_500L

/**
 * Come `rememberScrollState`, ma tornando su una pagina ritrova la posizione anche se i dati arrivano un attimo
 * dopo: le pagine che li caricano in background si disegnano prima corte e lo scorrimento normale veniva tagliato
 * all'altezza della pagina vuota (si tornava in cima). La posizione voluta si ricorda a parte e si riprende appena
 * la pagina è abbastanza lunga; se nel frattempo si scorre a mano, vince il dito.
 */
@Composable
fun rememberKeptScrollState(): ScrollState {
    val state = rememberScrollState()
    var wanted by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(state) {
        val target = wanted
        if (target > 0) {
            kotlinx.coroutines.withTimeoutOrNull(KEEP_SCROLL_WAIT_MS) {
                snapshotFlow { state.isScrollInProgress || (state.maxValue != Int.MAX_VALUE && state.maxValue >= target) }.first { it }
            }
            if (!state.isScrollInProgress && state.value != target && state.maxValue != Int.MAX_VALUE) {
                state.scrollTo(target.coerceAtMost(state.maxValue))
            }
        }
        snapshotFlow { state.value }.collect { wanted = it }
    }
    return state
}

/** Lo stesso di [rememberKeptScrollState] per gli elenchi lazy: si riprende la riga in cima e lo spostamento. */
@Composable
fun rememberKeptLazyListState(): androidx.compose.foundation.lazy.LazyListState {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    var wantedIndex by rememberSaveable { mutableIntStateOf(0) }
    var wantedOffset by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(state) {
        val index = wantedIndex
        val offset = wantedOffset
        if (index > 0 || offset > 0) {
            kotlinx.coroutines.withTimeoutOrNull(KEEP_SCROLL_WAIT_MS) {
                snapshotFlow { state.isScrollInProgress || state.layoutInfo.totalItemsCount > index }.first { it }
            }
            if (!state.isScrollInProgress && state.layoutInfo.totalItemsCount > 0 &&
                (state.firstVisibleItemIndex != index || state.firstVisibleItemScrollOffset != offset)
            ) state.scrollToItem(index.coerceAtMost(state.layoutInfo.totalItemsCount - 1), offset)
        }
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }.collect { (i, o) ->
            wantedIndex = i; wantedOffset = o
        }
    }
    return state
}

/** Scaffold comune: barra di navigazione, FAB opzionale, contenuto scrollabile. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnicumScreen(
    selectedItem: Route,
    onNavigate: (Route) -> Unit,
    floatingActionButton: @Composable () -> Unit = {},
    /** Dove sta il bottone: a destra (di solito) o al centro (la capsula della Home con Unica). */
    fabPosition: androidx.compose.material3.FabPosition = androidx.compose.material3.FabPosition.End,
    /** Se presente, tirando verso il basso compare la rotella di aggiornamento e si chiama questa funzione. */
    onRefresh: (() -> Unit)? = null,
    isRefreshing: Boolean = false,
    /** Se presente, uno swipe orizzontale cambia giorno: -1 = precedente, +1 = successivo; false se non si può. */
    onSwipeDay: ((Int) -> Boolean)? = null,
    /** Posizione dello scorrimento: chi mostra più pagine nella stessa schermata ne passa una per pagina. */
    scrollState: ScrollState = rememberKeptScrollState(),
    content: @Composable ColumnScope.() -> Unit
) {
    val haptics = rememberHaptics()
    Scaffold(
        containerColor = UnicumBackground,
        bottomBar = { BottomNavigationBar(selectedItem, onNavigate) },
        floatingActionButton = floatingActionButton,
        floatingActionButtonPosition = fabPosition,
        snackbarHost = { UndoSnackbar() }
    ) { innerPadding ->
        // La barra in basso galleggia: il contenuto le scorre sotto e finisce più su della barra e del +
        val topPad = Modifier.padding(top = innerPadding.calculateTopPadding())
        val bottomPad = innerPadding.calculateBottomPadding() + 96.dp
        val body: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(UnicumBackground)
                    .then(if (onSwipeDay != null) Modifier.pageSwipe(onSwipeDay) else Modifier)
                    .verticalScroll(scrollState)
                    .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = bottomPad)
            ) {
                // Le card possono aprire altre schermate (es. il Profilo dagli stati vuoti)
                CompositionLocalProvider(LocalNavigate provides onNavigate) { content() }
            }
        }
        // Velo sul contenuto quando il menu del + è aperto: un tocco lo chiude
        val scrim: @Composable () -> Unit = {
            androidx.compose.animation.AnimatedVisibility(
                FabMenu.open,
                enter = androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.fadeOut()
            ) {
                Box(
                    Modifier.fillMaxSize().background(UnicumBackground.copy(alpha = .82f))
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null
                        ) { FabMenu.open = false }
                )
            }
        }
        if (onRefresh != null) {
            val pullState = rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = { haptics.confirm(); onRefresh() },
                state = pullState,
                modifier = Modifier.fillMaxSize().then(topPad),
                // Rotella nei colori dell'app (di default sarebbe lilla)
                indicator = {
                    PullToRefreshDefaults.Indicator(
                        state = pullState,
                        isRefreshing = isRefreshing,
                        modifier = Modifier.align(Alignment.TopCenter),
                        containerColor = UnicumSurface,
                        color = UnicumPrimary
                    )
                },
                content = { body(); scrim() }
            )
        } else {
            Box(Modifier.fillMaxSize().then(topPad)) { body(); scrim() }
        }
    }
}

/**
 * Avviso in basso dopo un'eliminazione o un'aggiunta: "«Mela» eliminato · Ripristina" per 5 secondi, con il conto alla rovescia.
 * Legge [io.github.peol13.unicum.UnicumAppState.undo]; ogni nuova eliminazione sostituisce la precedente.
 */
@Composable
fun UndoSnackbar() {
    val host = remember { androidx.compose.material3.SnackbarHostState() }
    val action = io.github.peol13.unicum.UnicumAppState.undo
    val haptics = rememberHaptics()
    LaunchedEffect(action) {
        if (action == null) return@LaunchedEffect
        host.currentSnackbarData?.dismiss()
        // Resta UNDO_MS dalla nascita dell'azione, anche se nel frattempo si è cambiata schermata: allo scadere
        // showSnackbar viene annullata e l'avviso sparisce
        val left = undoMsLeft(action)
        if (left <= 0) { io.github.peol13.unicum.UnicumAppState.clearUndo(action); return@LaunchedEffect }
        val result = kotlinx.coroutines.withTimeoutOrNull(left) {
            host.showSnackbar(
                message = action.message,
                actionLabel = tr("Ripristina"),
                duration = androidx.compose.material3.SnackbarDuration.Indefinite
            )
        }
        if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
            haptics.confirm()
            action.undo()
        }
        io.github.peol13.unicum.UnicumAppState.clearUndo(action)
    }
    androidx.compose.material3.SnackbarHost(host) { data -> UndoCountdownSnackbar(data, action) }
}

/** Quanto resta l'avviso "Ripristina" (millisecondi). */
private const val UNDO_MS = 5_000L

/** Millisecondi che restano all'avviso di [action] (UNDO_MS da quando è nata). */
private fun undoMsLeft(action: io.github.peol13.unicum.UnicumAppState.UndoAction): Long =
    (UNDO_MS - (System.currentTimeMillis() - action.createdAt)).coerceIn(0L, UNDO_MS)

/** L'avviso con a sinistra un anello che si svuota in [UNDO_MS] e i secondi che restano al centro. */
@Composable
private fun UndoCountdownSnackbar(data: androidx.compose.material3.SnackbarData, action: io.github.peol13.unicum.UnicumAppState.UndoAction?) {
    // L'anello parte da quanto resta davvero (dopo un cambio di schermata non è pieno)
    val startLeft = remember(data) { action?.let(::undoMsLeft) ?: UNDO_MS }
    val progress = remember(data) { Animatable(startLeft.toFloat() / UNDO_MS) }
    LaunchedEffect(data) {
        progress.animateTo(0f, tween(startLeft.toInt(), easing = androidx.compose.animation.core.LinearEasing))
    }
    val track = UnicumBackground.copy(alpha = .22f)
    val ring = UnicumAccent
    Surface(
        modifier = Modifier.padding(12.dp),
        shape = RoundedCornerShape(18.dp),
        color = UnicumDark,
        contentColor = UnicumBackground,
        shadowElevation = 6.dp
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 3.dp.toPx()
                    val topLeft = Offset(stroke / 2, stroke / 2)
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
                    drawArc(ring, -90f, 360f * progress.value, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Text(
                    kotlin.math.ceil(progress.value * UNDO_MS / 1000f).toInt().toString(),
                    color = UnicumBackground, style = UnicumType.Note, fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                data.visuals.message, color = UnicumBackground, style = UnicumType.Detail,
                modifier = Modifier.weight(1f)
            )
            data.visuals.actionLabel?.let { label ->
                androidx.compose.material3.TextButton(onClick = { data.performAction() }) {
                    Text(label, color = UnicumAccent, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/**
 * Come [UnicumScreen] ma per elenchi lunghi: il contenuto è una lista lazy (si disegnano solo le righe a schermo).
 * Stessi margini e stessa barra in basso.
 */
@Composable
fun UnicumLazyScreen(
    selectedItem: Route,
    onNavigate: (Route) -> Unit,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberKeptLazyListState(),
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit
) {
    Scaffold(
        containerColor = UnicumBackground,
        bottomBar = { BottomNavigationBar(selectedItem, onNavigate) },
        snackbarHost = { UndoSnackbar() }
    ) { innerPadding ->
        CompositionLocalProvider(LocalNavigate provides onNavigate) {
            androidx.compose.foundation.lazy.LazyColumn(
                modifier = Modifier.fillMaxSize().padding(top = innerPadding.calculateTopPadding()).background(UnicumBackground),
                state = listState,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 20.dp, end = 20.dp, top = 16.dp, bottom = innerPadding.calculateBottomPadding() + 96.dp
                ),
                content = content
            )
        }
    }
}

/**
 * Swipe tra pagine (giorni, settimane, mesi): il contenuto segue un po' il dito e, oltre una soglia, si passa a
 * quella prima (verso destra) o dopo (verso sinistra). I grafici toccabili (ipnogramma, peso) hanno la precedenza,
 * come uno swipe annidato più interno. [onSwipe] si chiama quando il vecchio contenuto è già uscito: chiamandolo
 * prima, quello nuovo si vedrebbe uscire e poi rientrare (due volte).
 */
@Composable
internal fun Modifier.pageSwipe(onSwipe: (Int) -> Boolean): Modifier {
    val threshold = with(LocalDensity.current) { 90.dp.toPx() }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    return this
        .graphicsLayer {
            translationX = offset.value
            // Dissolvenza leggera mentre scorre
            alpha = 1f - (abs(offset.value) / size.width).coerceIn(0f, .35f)
        }
        .pointerInput(Unit) {
            var total = 0f
            detectHorizontalDragGestures(
                onDragStart = { total = 0f },
                onDragEnd = {
                    val dir = if (total < 0) 1 else -1
                    val width = size.width.toFloat()
                    scope.launch {
                        if (abs(total) > threshold) {
                            // Il vecchio contenuto esce, poi il nuovo entra dal lato opposto
                            offset.animateTo(-dir * width * .35f, tween(110, easing = FastOutLinearInEasing))
                            if (currentOnSwipe(dir)) {
                                haptics.tick()
                                offset.snapTo(dir * width * .35f)
                                offset.animateTo(0f, tween(260, easing = LinearOutSlowInEasing))
                                return@launch
                            }
                        }
                        offset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                    }
                },
                onDragCancel = { scope.launch { offset.animateTo(0f) } },
                onHorizontalDrag = { change, amount ->
                    total += amount
                    change.consume()
                    scope.launch { offset.snapTo(total * .35f) }
                }
            )
        }
}

@Composable
fun ScreenTitle(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            // Titolo della schermata: per TalkBack è un'intestazione (si salta da una all'altra)
            Text(title, color = UnicumDark, style = UnicumType.Screen, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
            Text(subtitle, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Body)
        }
        trailing()
    }
}

// ------------------------------------------------------------------
// Card e intestazioni
// ------------------------------------------------------------------

/** Se presente, tenendo premuta una card o un banner si chiama questa funzione (nella Home: modifica delle card). */
val LocalCardLongClick = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Tocco e pressione lunga di card e banner: la pressione lunga vibra e c'è solo dove [LocalCardLongClick] è fornito. */
@Composable
private fun Modifier.cardClicks(onClick: (() -> Unit)?): Modifier {
    val onLong = LocalCardLongClick.current
    val haptics = rememberHaptics()
    return when {
        onLong != null -> combinedClickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = if (onClick != null) LocalIndication.current else null,
            onClick = { onClick?.invoke() },
            onLongClick = { haptics.confirm(); onLong() }
        )
        onClick != null -> clickable { onClick() }
        else -> this
    }
}

@Composable
fun UnicumCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val base = modifier
        .fillMaxWidth()
        .clip(UnicumCardShape)
        .background(UnicumSurface.copy(alpha = .92f))
        .cardClicks(onClick)
    Surface(
        modifier = base,
        color = Color.Transparent,
        shape = UnicumCardShape,
        border = BorderStroke(1.dp, UnicumAccent.copy(alpha = .35f))
    ) {
        Column(Modifier.padding(padding), content = content)
    }
}

/** Bottone tondo con un'icona (calendario, indietro...), sulla superficie delle card. */
@Composable
fun RoundIconButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(UnicumSurface.copy(alpha = .92f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, description, tint = UnicumDark, modifier = Modifier.size(22.dp))
    }
}

/**
 * Il pallino del Profilo in alto a destra delle schermate principali: dalla 1.4.0 il Profilo non è più nella barra in
 * basso (al suo posto c'è Pasti, variante A scelta dall'utente l'1/12/2026). Apre il Profilo con [LocalNavigate].
 */
@Composable
fun ProfileAvatar() {
    val navigate = LocalNavigate.current
    val context = androidx.compose.ui.platform.LocalContext.current
    // La foto dell'account si legge dal file del telefono già all'apertura, senza aspettare la pagina Account
    androidx.compose.runtime.LaunchedEffect(Unit) { io.github.peol13.unicum.data.AccountStore.init(context) }
    val photo = io.github.peol13.unicum.data.AccountStore.photo
    Box(
        Modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(UnicumPrimary)
            .clickable { navigate(io.github.peol13.unicum.ui.Route.Profilo) },
        contentAlignment = Alignment.Center
    ) {
        if (photo != null) {
            androidx.compose.foundation.Image(
                bitmap = photo.asImageBitmap(),contentDescription = tr("Profilo e impostazioni"),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.size(46.dp)
            )
        } else Icon(Icons.Rounded.Person, tr("Profilo e impostazioni"), tint = UnicumOnPrimary, modifier = Modifier.size(26.dp))
    }
}

/**
 * Finestra di dialogo dell'app: fondo crema arrotondato, largo quasi quanto lo schermo,
 * contenuto in colonna che scorre se non ci sta.
 */
@Composable
fun UnicumDialog(
    onDismiss: () -> Unit,
    spacing: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.92f), shape = RoundedCornerShape(28.dp), color = UnicumBackground) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(spacing),
                content = content
            )
        }
    }
}

@Composable
fun IconBadge(icon: ImageVector, modifier: Modifier = Modifier, size: Dp = 34.dp) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(UnicumAccent.copy(alpha = .35f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = UnicumPrimary, modifier = Modifier.size(size * .58f))
    }
}

/** Se true, le card senza azione non mostrano la propria intestazione (il titolo è già sopra, in una sezione). */
val LocalHideCardTitle = compositionLocalOf { false }

/** Intestazione di una card: icona + titolo, con azione facoltativa a destra ("Dettagli ›"). */
@Composable
fun CardHeader(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: () -> Unit = {}
) {
    if (LocalHideCardTitle.current && action == null) return
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon)
            Spacer(Modifier.width(10.dp))
            Text(title, color = UnicumDark, style = UnicumType.Card, fontWeight = FontWeight.SemiBold)
        }
        if (action != null) {
            Row(
                modifier = Modifier.clickable { onAction() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(action, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption)
                Icon(
                    Icons.Rounded.ChevronRight, null,
                    tint = UnicumDark.copy(alpha = .55f), modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/** Banner teal con messaggio principale in alto nella dashboard. */
@Composable
fun TealBanner(
    icon: ImageVector,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(UnicumCardShape)
            .background(UnicumGradient)
            .cardClicks(onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(Color.White.copy(alpha = .14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(text, color = Color.White.copy(alpha = .82f), style = UnicumType.Caption, lineHeight = 17.sp)
        }
        if (onClick != null) {
            Icon(Icons.Rounded.ChevronRight, null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }
}

// ------------------------------------------------------------------
// Pulsanti
// ------------------------------------------------------------------

@Composable
fun UnicumButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** Versione più bassa e con testo più piccolo, per i tasti di servizio (es. "Sincronizza ora"). */
    compact: Boolean = false
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        // Almeno 52 dp, non esattamente: con il carattere grande del telefono il testo va a capo e deve restare visibile
        modifier = modifier.fillMaxWidth().heightIn(min = if (compact) 38.dp else 52.dp),
        shape = RoundedCornerShape(if (compact) 12.dp else 16.dp),
        contentPadding = if (compact) androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp) else ButtonDefaults.ContentPadding,
        colors = ButtonDefaults.buttonColors(
            containerColor = UnicumPrimary,
            contentColor = UnicumOnPrimary,
            disabledContainerColor = UnicumPrimary.copy(alpha = .30f),
            disabledContentColor = UnicumOnPrimary.copy(alpha = .85f)
        )
    ) {
        Text(text, style = if (compact) UnicumType.Detail else UnicumType.Emphasis, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/**
 * Riga "Mostra dettagli ⌄" dentro una card: apre e chiude una parte secondaria (il contenuto va messo
 * sotto con `if (open)`). Sopra c'è una linea sottile che la separa dal resto della card.
 */
@Composable
fun ExpandRow(open: Boolean, label: String, onToggle: () -> Unit, openLabel: String = tr("Nascondi")) {
    Spacer(Modifier.height(12.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(UnicumAccent.copy(alpha = .35f)))
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onToggle() }
            .padding(top = 12.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            if (open) openLabel else label, color = UnicumPrimary, style = UnicumType.Caption,
            fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f)
        )
        Icon(
            if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null,
            tint = UnicumPrimary, modifier = Modifier.size(20.dp)
        )
    }
}

/** Card-pulsante che porta a un'altra pagina (es. "Tutte le corse"): icona, titolo, sottotitolo, freccia. */
@Composable
fun LinkCard(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    UnicumCard(onClick = onClick, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = UnicumDark, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = UnicumDark.copy(alpha = .45f), modifier = Modifier.size(22.dp))
        }
    }
}

/** Chip selezionabile (filtri, tipo pasto, scelta schermata...); [compact] = più piccolo, per le categorie. */
@Composable
fun UnicumChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    /** Margine ai lati del testo, quando più chip devono stare sulla stessa riga. */
    sidePadding: Dp = if (compact) 12.dp else 14.dp
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) UnicumPrimary else UnicumSurface)
            .border(1.dp, if (selected) UnicumPrimary else UnicumAccent.copy(alpha = .6f), RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = sidePadding, vertical = if (compact) 6.dp else 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = if (selected) UnicumOnPrimary else UnicumDark,
            style = if (compact) UnicumType.Caption else UnicumType.Detail,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

/**
 * Selettore a segmenti di uguale larghezza (tipo di pasto, quantità rapide...): occupa tutta la riga
 * e non va mai oltre il bordo, anche su schermi stretti. [selected] = null: nessuno scelto.
 */
@Composable
fun UnicumSegmented(
    options: List<String>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
    style: androidx.compose.ui.text.TextStyle = UnicumType.Detail
) {
    val shape = RoundedCornerShape(50)
    val haptics = rememberHaptics()
    Row(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(UnicumSurface)
            .border(1.dp, UnicumAccent.copy(alpha = .6f), shape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(shape)
                    .background(if (on) UnicumPrimary else Color.Transparent)
                    .clickable { if (i != selected) haptics.tick(); onSelect(i) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    color = if (on) UnicumOnPrimary else UnicumDark,
                    style = style,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
fun UnicumFab(onClick: () -> Unit, expanded: Boolean = false) {
    // Stessa misura e stessa ombra in tutte le schermate
    Box(
        Modifier.shadow(10.dp, CircleShape, ambientColor = UnicumDark.copy(alpha = .22f), spotColor = UnicumDark.copy(alpha = .22f))
            .size(FabSize).clip(CircleShape).background(UnicumPrimary).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (expanded) Icons.Rounded.Close else Icons.Rounded.Add,
            if (expanded) tr("Chiudi") else tr("Aggiungi"), tint = UnicumOnPrimary, modifier = Modifier.size(24.dp)
        )
    }
}

/** Diametro del + in ogni schermata (e altezza della pillola di Unica accanto, nella Home). */
val FabSize = 50.dp

@Composable
fun unicumFieldColors() = OutlinedTextFieldDefaults.colors(
    // testo scritto dall'utente: scuro (o chiaro in tema scuro), ben contrastato
    focusedTextColor = UnicumDark,
    unfocusedTextColor = UnicumDark,
    // bordo visibile anche a campo non selezionato
    focusedBorderColor = UnicumPrimary,
    unfocusedBorderColor = UnicumDark.copy(alpha = .35f),
    focusedLabelColor = UnicumPrimary,
    unfocusedLabelColor = UnicumDark.copy(alpha = .75f),
    focusedSuffixColor = UnicumDark.copy(alpha = .8f),
    unfocusedSuffixColor = UnicumDark.copy(alpha = .8f),
    focusedPlaceholderColor = UnicumDark.copy(alpha = .55f),
    unfocusedPlaceholderColor = UnicumDark.copy(alpha = .55f),
    focusedLeadingIconColor = UnicumPrimary,
    unfocusedLeadingIconColor = UnicumPrimary,
    focusedTrailingIconColor = UnicumDark.copy(alpha = .7f),
    unfocusedTrailingIconColor = UnicumDark.copy(alpha = .7f),
    cursorColor = UnicumPrimary,
    focusedContainerColor = UnicumSurface,
    unfocusedContainerColor = UnicumSurface
)

/** Testo dei campi: più grande e un po' più marcato del testo normale (mantiene Montserrat). */
@Composable
fun unicumFieldTextStyle() = UnicumType.Heading.copy(fontWeight = FontWeight.Medium)

// ------------------------------------------------------------------
// Indicatori
// ------------------------------------------------------------------

private val GrowEasing = FastOutSlowInEasing

/**
 * Valore animato: alla prima comparsa parte da 0 e cresce fino a [target], ai cambi successivi si sposta
 * con una transizione breve. Con "Rimuovi animazioni" attivo nel telefono Compose salta l'animazione.
 */
@Composable
fun animatedFraction(target: Float, durationMillis: Int = 900): Float {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val value by animateFloatAsState(
        if (started) target else 0f, tween(durationMillis, easing = GrowEasing), label = "fraction"
    )
    return value
}

/** Numero intero che "conta" fino al valore (calorie, minuti) con la stessa regola di [animatedFraction]. */
@Composable
fun animatedCount(target: Int, durationMillis: Int = 900): Int {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val value by animateIntAsState(
        if (started) target else 0, tween(durationMillis, easing = GrowEasing), label = "count"
    )
    return value
}

/** Anello di progresso con sfumatura teal; il contenuto va al centro. */
@Composable
fun RingGauge(
    progress: Float,
    modifier: Modifier = Modifier,
    size: Dp = 140.dp,
    stroke: Dp = 13.dp,
    content: @Composable () -> Unit
) {
    val trackColor = UnicumTrack
    val ringStart = UnicumSecondary
    val ringEnd = UnicumPrimary
    val animated = animatedFraction(progress.coerceIn(0f, 1f))
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = stroke.toPx()
            val inset = s / 2f
            val arcSize = Size(this.size.width - s, this.size.height - s)
            drawArc(
                trackColor, -90f, 360f, false,
                topLeft = Offset(inset, inset), size = arcSize,
                style = Stroke(s, cap = StrokeCap.Round)
            )
            val p = animated
            if (p > 0.001f) {
                drawArc(
                    brush = Brush.sweepGradient(
                        0f to ringStart,
                        p.coerceAtLeast(.05f) to ringEnd,
                        1f to ringEnd
                    ),
                    startAngle = -90f, sweepAngle = 360f * p, useCenter = false,
                    topLeft = Offset(inset, inset), size = arcSize,
                    style = Stroke(s, cap = StrokeCap.Round)
                )
            }
        }
        content()
    }
}

/** Barra sottile di avanzamento con sfumatura. */
@Composable
fun ThinProgress(
    fraction: Float,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
    color: Color = UnicumPrimary
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = .16f))
    ) {
        val target = fraction.coerceIn(0f, 1f)
        val f = animatedFraction(if (target > 0f) target.coerceAtLeast(.03f) else 0f)
        if (f > 0.001f) {
            Box(
                Modifier
                    .fillMaxWidth(f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(Brush.horizontalGradient(listOf(color, color.copy(alpha = .65f))))
            )
        }
    }
}

/** Mini grafico a barre (es. ultimi 7 giorni). L'ultima barra è evidenziata. */
@Composable
fun MiniBars(
    values: List<Int>,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp
) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    Row(
        modifier = modifier.fillMaxWidth().height(height),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        values.forEachIndexed { i, v ->
            val last = i == values.lastIndex
            val frac = (v.toFloat() / max).coerceIn(0f, 1f)
            // Le barre crescono dal basso, una dopo l'altra
            val h = animatedFraction(if (v == 0) .06f else frac.coerceAtLeast(.12f), durationMillis = 600 + i * 60)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight(h.coerceAtLeast(.02f))
                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                    .background(
                        if (last) UnicumPrimary
                        else UnicumSecondary.copy(alpha = if (v == 0) .25f else .7f)
                    )
            )
        }
    }
}

/**
 * Linea del deficit: verde = deficit pari o superiore all'obiettivo, giallo = in deficit ma
 * sotto l'obiettivo, rosso = surplus. Il triangolo indica a che punto sei.
 *
 * @param deficit calorie bruciate meno calorie assunte (negativo = surplus)
 * @param goalDeficit deficit obiettivo in kcal; negativo = surplus voluto, e allora i colori si invertono
 * (verde = surplus raggiunto, rosso = deficit)
 */
@Composable
fun DeficitLine(deficit: Int, goalDeficit: Int, modifier: Modifier = Modifier) {
    val balance = -DayEnergy.toward(deficit, goalDeficit)
    val goal = if (goalDeficit != 0) kotlin.math.abs(goalDeficit).toFloat() else 500f
    val minimum = -2f * goal
    val maximum = goal
    val normalized = animatedFraction(((balance - minimum) / (maximum - minimum)).coerceIn(0f, 1f))
    val markerColor = UnicumDark
    // zone: [-2g, -g] verde · [-g, 0] giallo · [0, +g] rosso
    // Per TalkBack la linea colorata diventa una frase
    val description = when {
        goalDeficit >= 0 && deficit >= 0 -> tr("Deficit di %,d kcal, obiettivo %,d kcal", deficit, goalDeficit)
        goalDeficit >= 0 -> tr("Surplus di %,d kcal, obiettivo di deficit %,d kcal", -deficit, goalDeficit)
        deficit <= 0 -> tr("Surplus di %,d kcal, obiettivo di surplus %,d kcal", -deficit, -goalDeficit)
        else -> tr("Deficit di %,d kcal, obiettivo di surplus %,d kcal", deficit, -goalDeficit)
    }
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description }) {
        Canvas(Modifier.fillMaxWidth().height(9.dp)) {
            val x = normalized * size.width
            val path = Path().apply {
                moveTo(x, size.height)
                lineTo(x - 5.dp.toPx(), 0f)
                lineTo(x + 5.dp.toPx(), 0f)
                close()
            }
            drawPath(path, markerColor)
        }
        Spacer(Modifier.height(2.dp))
        Row(
            Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50))
        ) {
            Box(Modifier.weight(1f).fillMaxHeight().background(DeficitGreen))
            Box(Modifier.weight(1f).fillMaxHeight().background(DeficitYellow))
            Box(Modifier.weight(1f).fillMaxHeight().background(DeficitRed))
        }
    }
}
