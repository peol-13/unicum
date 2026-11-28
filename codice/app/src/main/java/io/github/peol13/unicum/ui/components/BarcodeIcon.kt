package io.github.peol13.unicum.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Icona "scansiona codice a barre" nello stile Material Rounded (Material Icons ha solo il QR):
 * gli angoli della cornice come QrCodeScanner e, al centro, barre verticali di spessore diverso.
 * Il colore arriva dal tint di Icon.
 */
val BarcodeScanIcon: ImageVector by lazy {
    val ink = SolidColor(Color.Black)
    ImageVector.Builder("BarcodeScan", 24.dp, 24.dp, 24f, 24f).apply {
        // Angoli della cornice
        path(stroke = ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(3f, 7.5f); verticalLineTo(5f); curveTo(3f, 3.9f, 3.9f, 3f, 5f, 3f); horizontalLineTo(7.5f)
            moveTo(16.5f, 3f); horizontalLineTo(19f); curveTo(20.1f, 3f, 21f, 3.9f, 21f, 5f); verticalLineTo(7.5f)
            moveTo(21f, 16.5f); verticalLineTo(19f); curveTo(21f, 20.1f, 20.1f, 21f, 19f, 21f); horizontalLineTo(16.5f)
            moveTo(7.5f, 21f); horizontalLineTo(5f); curveTo(3.9f, 21f, 3f, 20.1f, 3f, 19f); verticalLineTo(16.5f)
        }
        // Barre: spesse e sottili alternate
        listOf(7.6f to 1.7f, 10.1f to 0.9f, 12.3f to 1.7f, 14.7f to 0.9f, 16.6f to 1.5f).forEach { (x, w) ->
            path(stroke = ink, strokeLineWidth = w, strokeLineCap = StrokeCap.Round) {
                moveTo(x, 8.5f); verticalLineTo(15.5f)
            }
        }
    }.build()
}
