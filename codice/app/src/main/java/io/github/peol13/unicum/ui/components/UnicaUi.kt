package io.github.peol13.unicum.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.IconButton
import androidx.compose.ui.text.style.TextAlign
import io.github.peol13.unicum.ui.theme.UnicumBackground
import io.github.peol13.unicum.ui.theme.UnicumOnPrimary
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import io.github.peol13.unicum.data.AccountStore
import io.github.peol13.unicum.data.UnicaPhoto
import io.github.peol13.unicum.data.UnicaConsent
import io.github.peol13.unicum.data.UnicaQuota
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.ui.theme.UnicumAccent
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumType
import kotlinx.coroutines.launch
import java.io.File

// ------------------------------------------------------------------
// Unica: il segno, l'icona "foto con AI", la pillola della Home, il contatore e la finestra "Pasto con AI".
// ------------------------------------------------------------------

/**
 * Il segno di Unica: lo stesso simbolo di UNICUM ([UnicumLogoMark], tre cerchi e la linea del battito, con i colori del
 * tema chiaro o scuro). [size] = lato del disegno vero e proprio: il simbolo occupa circa il 56% della sua area.
 */
@Composable
fun UnicaMark(size: Dp = 28.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).wrapContentSize(unbounded = true), contentAlignment = Alignment.Center) {
        UnicumLogoMark(size = size * 1.8f)
    }
}

/**
 * Icona "foto del piatto con l'AI": una fotocamera con la scintilla che nelle app indica l'AI, nello stile lineare
 * di [BarcodeScanIcon] (le due stanno affiancate nella ricerca degli alimenti). Il colore arriva dal tint.
 */
val AiPhotoIcon: ImageVector by lazy {
    val ink = SolidColor(Color.Black)
    ImageVector.Builder("AiPhoto", 24.dp, 24.dp, 24f, 24f).apply {
        // Corpo della fotocamera, con il mirino in alto (lasciato aperto a destra per la scintilla)
        path(stroke = ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(13.5f, 8f)
            horizontalLineTo(12.2f); lineTo(11f, 6f); horizontalLineTo(7f); lineTo(5.8f, 8f); horizontalLineTo(4.5f)
            curveTo(3.1f, 8f, 2f, 9.1f, 2f, 10.5f)
            verticalLineTo(18.5f)
            curveTo(2f, 19.9f, 3.1f, 21f, 4.5f, 21f)
            horizontalLineTo(16.5f)
            curveTo(17.9f, 21f, 19f, 19.9f, 19f, 18.5f)
            verticalLineTo(13.5f)
        }
        // Obiettivo
        path(stroke = ink, strokeLineWidth = 2f) {
            moveTo(13.6f, 14.5f)
            curveTo(13.6f, 16.3f, 12.2f, 17.6f, 10.5f, 17.6f)
            curveTo(8.8f, 17.6f, 7.4f, 16.3f, 7.4f, 14.5f)
            curveTo(7.4f, 12.8f, 8.8f, 11.4f, 10.5f, 11.4f)
            curveTo(12.2f, 11.4f, 13.6f, 12.8f, 13.6f, 14.5f)
            close()
        }
        // Scintilla grande e scintilla piccola
        path(fill = ink) {
            moveTo(18.5f, 1.5f)
            curveTo(18.9f, 4.2f, 19.8f, 5.1f, 22.5f, 5.5f)
            curveTo(19.8f, 5.9f, 18.9f, 6.8f, 18.5f, 9.5f)
            curveTo(18.1f, 6.8f, 17.2f, 5.9f, 14.5f, 5.5f)
            curveTo(17.2f, 5.1f, 18.1f, 4.2f, 18.5f, 1.5f)
            close()
        }
        path(fill = ink) {
            moveTo(22f, 9.5f)
            curveTo(22.15f, 10.6f, 22.4f, 10.85f, 23.5f, 11f)
            curveTo(22.4f, 11.15f, 22.15f, 11.4f, 22f, 12.5f)
            curveTo(21.85f, 11.4f, 21.6f, 11.15f, 20.5f, 11f)
            curveTo(21.6f, 10.85f, 21.85f, 10.6f, 22f, 9.5f)
            close()
        }
    }.build()
}


/**
 * Quanto resta oggi ("2 su 3 foto", "4 su 5 messaggi"). Non compare per chi non ha limiti (l'utente, in prova).
 * Finiti: sfondo rosato e "Torna domani".
 */
@Composable
fun UnicaQuotaBadge(kind: UnicaQuota.Kind, modifier: Modifier = Modifier) {
    val left = UnicaQuota.left(LocalContext.current, kind) ?: return
    val out = left == 0
    val text = when {
        out -> tr("Torna domani")
        kind == UnicaQuota.Kind.PHOTO -> tr("%d su %d foto", left, kind.limit)
        else -> tr("%d su %d messaggi", left, kind.limit)
    }
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(if (out) DeleteRed.copy(alpha = .14f) else UnicumAccent.copy(alpha = .35f))
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(text, color = if (out) DeleteRed else UnicumPrimary, style = UnicumType.Caption, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * "Pasto con AI": scatti o scegli la foto del piatto, la vedi in anteprima, aggiungi se vuoi una didascalia (es.
 * "pasta 120 g, con olio") e solo allora Unica la guarda; alimenti e grammi vanno a [onFoods] per metterli nel pasto
 * (da controllare prima di salvare: niente viene scritto da qui). Stessa finestra dalla ricerca degli alimenti e dalla
 * voce del + della Home, stesso contatore di foto (si conta solo quando Unica guarda la foto).
 * 8/12/2026, richiesta dell'utente: didascalia dopo la foto (prima si scriveva prima di scattare) e grafica nuova.
 */
@Composable
fun AiPhotoDialog(onDismiss: () -> Unit, onFoods: (UnicaPhoto.Result) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hint by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var signedIn by remember { mutableStateOf(AccountStore.signedIn) }
    val canUse = UnicaQuota.canUse(context, UnicaQuota.Kind.PHOTO)

    fun analyze() {
        val bytes = photo ?: return
        if (!UnicaConsent.granted(context)) { UnicaConsent.require(context) { analyze() }; return }
        working = true
        message = null
        scope.launch {
            try {
                val r = UnicaPhoto.recognize(context, bytes, hint.trim())
                // In prova: chi ha letto la foto, per capire quale modello funziona meglio
                if (UnicaQuota.unlimited && r.model.isNotBlank()) android.widget.Toast.makeText(context, tr("Foto letta da %s", r.model), android.widget.Toast.LENGTH_LONG).show()
                if (r.foods.isEmpty()) {
                    message = r.note ?: tr("Non riesco a riconoscere il cibo in questa foto. Prova con un'altra inquadratura, oppure cerca gli alimenti.")
                } else onFoods(r)
            } catch (e: AccountStore.AccountException) {
                message = e.message
            } catch (e: Exception) {
                message = tr("Unica non risponde: controlla la connessione e riprova.")
            }
            working = false
        }
    }

    fun load(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            try { photo = AccountStore.aiPhoto(context, uri); message = null } catch (e: Exception) { message = e.message ?: tr("Non riesco a leggere questa foto") }
        }
    }

    // Fotocamera: la foto va in un file della cache, passato all'app della fotocamera con il FileProvider
    val shot = remember { File(File(context.cacheDir, "ai").apply { mkdirs() }, "piatto.jpg") }
    val shotUri = remember { FileProvider.getUriForFile(context, context.packageName + ".fileprovider", shot) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) load(shotUri) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { load(it) }
    // L'app dichiara il permesso della fotocamera (codice a barre): senza averlo, Android non apre nemmeno quella di sistema
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) camera.launch(shotUri) else message = tr("Senza il permesso della fotocamera puoi scegliere una foto dalla galleria.")
    }
    fun takePhoto() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) camera.launch(shotUri)
        else permission.launch(Manifest.permission.CAMERA)
    }
    fun pickPhoto() = gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    // Senza account: prima la schermata di accesso, poi (appena entrati) la finestra della foto
    if (!signedIn) {
        SignInSheet(SignInReason.AI, onDismiss = onDismiss, onSignedIn = { signedIn = true })
        return
    }

    UnicumDialog(onDismiss = { if (!working) onDismiss() }) {
        // Intestazione: segno, titolo, foto rimaste oggi e chiudi
        Row(verticalAlignment = Alignment.CenterVertically) {
            UnicaMark(30.dp)
            Spacer(Modifier.width(10.dp))
            Text(tr("Pasto con AI"), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            UnicaQuotaBadge(UnicaQuota.Kind.PHOTO)
            if (!working) {
                Spacer(Modifier.width(4.dp))
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Close, tr("Chiudi"), tint = UnicumDark.copy(alpha = .6f), modifier = Modifier.size(20.dp))
                }
            }
        }
        val bytes = photo
        when {
            !canUse && bytes == null -> {
                Text(
                    tr("Hai usato le %d foto di oggi. Unica torna domani: intanto puoi cercare gli alimenti o scansionare il codice a barre.", UnicaQuota.Kind.PHOTO.limit),
                    color = UnicumDark.copy(alpha = .75f), style = UnicumType.Body
                )
                UnicumButton(tr("Ho capito"), onClick = onDismiss)
            }
            // 1. Nessuna foto ancora: il riquadro con la fotocamera e le due strade
            bytes == null -> {
                PhotoPlaceholder(onClick = ::takePhoto)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PhotoSourceButton(Icons.Rounded.PhotoCamera, tr("Scatta"), filled = true, modifier = Modifier.weight(1f), onClick = ::takePhoto)
                    PhotoSourceButton(Icons.Rounded.PhotoLibrary, tr("Galleria"), filled = false, modifier = Modifier.weight(1f), onClick = ::pickPhoto)
                }
                message?.let { Text(it, color = DeleteRed, style = UnicumType.Detail) }
            }
            // 2. Foto scelta: anteprima, didascalia facoltativa e "Riconosci" (3. mentre Unica guarda, il velo sulla foto)
            else -> {
                PhotoPreview(bytes, working, onChange = { if (!working) { photo = null; message = null } })
                OutlinedTextField(
                    value = hint, onValueChange = { hint = it.take(160) }, modifier = Modifier.fillMaxWidth(),
                    enabled = !working,
                    label = { Text(tr("Didascalia (facoltativa)"), style = UnicumType.Detail) },
                    placeholder = { Text(tr("es. pasta 120 g, condita con olio"), style = UnicumType.Detail) },
                    minLines = 1, maxLines = 3, shape = RoundedCornerShape(16.dp), colors = unicumFieldColors()
                )
                message?.let { Text(it, color = DeleteRed, style = UnicumType.Detail) }
                if (!canUse) Text(
                    tr("Hai usato le %d foto di oggi. Unica torna domani: intanto puoi cercare gli alimenti o scansionare il codice a barre.", UnicaQuota.Kind.PHOTO.limit),
                    color = UnicumDark.copy(alpha = .75f), style = UnicumType.Detail
                )
                UnicumButton(
                    if (message == null) tr("Riconosci gli alimenti") else tr("Riprova"),
                    onClick = ::analyze, enabled = !working && canUse
                )
            }
        }
    }
}

/** Il riquadro grande prima della foto: fotocamera nel cerchio e il consiglio su come inquadrare. Tocco = scatta. */
@Composable
private fun PhotoPlaceholder(onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(UnicumAccent.copy(alpha = .22f))
            .border(1.dp, UnicumAccent.copy(alpha = .7f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(UnicumBackground), contentAlignment = Alignment.Center) {
            Icon(AiPhotoIcon, null, tint = UnicumPrimary, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(tr("Fotografa il piatto"), color = UnicumDark, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            tr("Dall'alto, con tutto dentro. Unica riconosce gli alimenti e stima i grammi: li controlli prima di salvare."),
            color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption, textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun PhotoSourceButton(icon: ImageVector, label: String, filled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .clip(shape)
            .then(if (filled) Modifier.background(UnicumPrimary) else Modifier.border(1.dp, UnicumPrimary.copy(alpha = .5f), shape))
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val fg = if (filled) UnicumOnPrimary else UnicumPrimary
        Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = fg, style = UnicumType.Body, fontWeight = FontWeight.SemiBold)
    }
}

/** La foto scelta, grande e arrotondata; "Cambia" in alto a destra. Mentre Unica guarda: velo scuro e rotellina. */
@Composable
private fun PhotoPreview(bytes: ByteArray, working: Boolean, onChange: () -> Unit) {
    val bmp = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
    Box(Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(22.dp)).background(UnicumAccent.copy(alpha = .3f))) {
        if (bmp != null) Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        if (working) {
            Column(
                Modifier.matchParentSize().background(Color.Black.copy(alpha = .45f)),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(10.dp))
                Text(tr("Unica guarda il piatto…"), color = Color.White, style = UnicumType.Body, fontWeight = FontWeight.Medium)
            }
        } else {
            Row(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = .5f))
                    .clickable(onClick = onChange)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Refresh, null, tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("Cambia foto"), color = Color.White, style = UnicumType.Caption, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
