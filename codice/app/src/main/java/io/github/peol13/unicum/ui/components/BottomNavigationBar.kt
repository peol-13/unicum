package io.github.peol13.unicum.ui.components

import io.github.peol13.unicum.ui.Route

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Restaurant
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
import androidx.compose.ui.unit.dp
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumSurface

private data class NavItem(val route: Route.Tab, val icon: ImageVector)

private val navItems = listOf(
    NavItem(Route.Home, Icons.Rounded.Home),
    NavItem(Route.Allenamenti, Icons.AutoMirrored.Rounded.DirectionsRun),
    NavItem(Route.Pasti, Icons.Rounded.Restaurant),
    NavItem(Route.Statistiche, Icons.Rounded.BarChart),
    NavItem(Route.Diario, Icons.Rounded.CalendarMonth)
)

/**
 * La barra in basso (3/12/2026, sul modello di quella di Instagram chiesto dall'utente): una pillola che galleggia sopra
 * il contenuto, solo icone, e dietro la voce scelta una pillola più chiara. Colori, bordo e icone arrotondate dell'app.
 * Il nome di ogni voce resta per TalkBack.
 */
@Composable
fun BottomNavigationBar(
    selectedItem: Route,
    onItemSelected: (Route) -> Unit
) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(14.dp, shape, ambientColor = UnicumDark.copy(alpha = .25f), spotColor = UnicumDark.copy(alpha = .25f))
                .clip(shape)
                .background(UnicumSurface)
                .border(1.dp, UnicumAccent.copy(alpha = .45f), shape)
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            navItems.forEach { item ->
                val selected = selectedItem == item.route
                val pill by animateColorAsState(
                    if (selected) UnicumPrimary.copy(alpha = .13f) else Color.Transparent, tween(220), label = "pill"
                )
                val tint by animateColorAsState(
                    if (selected) UnicumPrimary else UnicumDark.copy(alpha = .5f), tween(220), label = "tint"
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(56.dp)
                        .clip(shape)
                        .background(pill)
                        .selectable(
                            selected = selected,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab
                        ) { onItemSelected(item.route) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(item.icon, item.route.label, tint = tint, modifier = Modifier.size(27.dp))
                }
            }
        }
    }
}
