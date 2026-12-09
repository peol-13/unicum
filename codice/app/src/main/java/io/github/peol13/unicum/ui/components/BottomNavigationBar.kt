package io.github.peol13.unicum.ui.components

import io.github.peol13.unicum.ui.Route

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.ui.screens.UnicaChatLauncher
import androidx.compose.ui.unit.dp
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumSurface

/** Una voce della barra: una schermata, oppure (route null) il segno di Unica al centro, che apre una chat nuova. */
private data class NavItem(val route: Route.Tab?, val icon: ImageVector?)

/**
 * Le voci della barra. Dall'8/12/2026 al centro c'è il segno di Unica al posto dei Pasti (il piano dei pasti si apre dal
 * Riepilogo). Finché Unica non c'è (1.4) il segno apre "Unica sta arrivando".
 */
private val navItems: List<NavItem>
    get() = listOf(
        NavItem(Route.Home, Icons.Rounded.Home),
        NavItem(Route.Allenamenti, Icons.AutoMirrored.Rounded.DirectionsRun),
        NavItem(null, null),
        NavItem(Route.Statistiche, Icons.Rounded.BarChart),
        NavItem(Route.Diario, Icons.Rounded.CalendarMonth)
    )

/**
 * La barra in basso (3/12/2026, sul modello di quella di Instagram chiesto dall'utente): una pillola che galleggia sopra
 * il contenuto, solo icone, e dietro la voce scelta una pillola più chiara. Colori, bordo e icone arrotondate dell'app.
 * Il nome di ogni voce resta per TalkBack. L'8/12/2026 più bassa e più vicina al bordo, come quella di Instagram di oggi:
 * 56 dp di altezza, appena sopra la lineetta dei gesti (prima aveva in più tutto il margine della barra di sistema).
 */
@Composable
fun BottomNavigationBar(
    selectedItem: Route,
    onItemSelected: (Route) -> Unit
) {
    val shape = RoundedCornerShape(50)
    val gestures = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = (gestures - 2.dp).coerceAtLeast(10.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(10.dp, shape, ambientColor = UnicumDark.copy(alpha = .22f), spotColor = UnicumDark.copy(alpha = .22f))
                .clip(shape)
                .background(UnicumSurface)
                .border(1.dp, UnicumAccent.copy(alpha = .45f), shape)
                .padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            navItems.forEach { item ->
                if (item.route == null) {
                    val label = if (io.github.peol13.unicum.data.UnicaQuota.visible) tr("chatta con %s", "Unica") else tr("Unica sta arrivando")
                    Box(
                        Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clip(shape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClickLabel = label
                            ) { UnicaChatLauncher.open(fresh = true) }
                            .semantics { contentDescription = label },
                        contentAlignment = Alignment.Center
                    ) { UnicaMark(40.dp) } // 8/12/2026: più grande delle altre icone, per invogliare a toccarlo
                    return@forEach
                }
                val route = item.route
                val selected = selectedItem == route
                val pill by animateColorAsState(
                    if (selected) UnicumPrimary.copy(alpha = .13f) else Color.Transparent, tween(220), label = "pill"
                )
                val tint by animateColorAsState(
                    if (selected) UnicumPrimary else UnicumDark.copy(alpha = .5f), tween(220), label = "tint"
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(46.dp)
                        .clip(shape)
                        .background(pill)
                        .selectable(
                            selected = selected,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab
                        ) { onItemSelected(route) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(item.icon!!, route.label, tint = tint, modifier = Modifier.size(25.dp))
                }
            }
        }
    }
}
