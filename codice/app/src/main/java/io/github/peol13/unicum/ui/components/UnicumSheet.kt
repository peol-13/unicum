package io.github.peol13.unicum.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumBackground
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumType

/**
 * Foglio che sale dal basso nei colori dell'app (come la registrazione del pasto): titolo e sottotitolo facoltativi con
 * la X, contenuto in colonna che scorre. Si chiude trascinandolo giù, con Indietro o con la X.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnicumSheet(
    onDismiss: () -> Unit,
    title: String? = null,
    subtitle: String? = null,
    spacing: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = UnicumBackground,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = UnicumAccent) }
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(spacing)
        ) {
            if (title != null) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(title, color = UnicumDark, style = UnicumType.Section, fontWeight = FontWeight.SemiBold)
                        subtitle?.let { Text(it, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Detail) }
                    }
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, tr("Chiudi"), tint = UnicumDark) }
                }
            }
            content()
        }
    }
}

/** Etichetta maiuscola piccola sopra un gruppo di campi ("QUANDO L'HAI FATTA?"). */
@Composable
fun SheetLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(io.github.peol13.unicum.i18n.I18n.locale), color = UnicumDark.copy(alpha = .55f),
        style = UnicumType.Caption, fontWeight = FontWeight.Medium, modifier = modifier.padding(top = 6.dp)
    )
}

/**
 * Spazi di sistema per i fogli alti (chat di Unica, pasto, accesso), da passare a `contentWindowInsets`.
 * Quelli di Material mettono in alto lo spazio della barra di stato meno quanto il foglio è salito: con un foglio a
 * frazione dello schermo (`fillMaxHeight(0.9x)`) un colpo verso l'alto dalla lineetta lo faceva rimbalzare oltre la
 * cima, lo spazio cambiava, il foglio cambiava altezza e con lui il punto d'arrivo, e tutto tremava. Qui solo il basso
 * (barra dei gesti e tastiera), che non dipende dalla posizione del foglio.
 */
val TallSheetInsets: WindowInsets
    @Composable get() = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)
