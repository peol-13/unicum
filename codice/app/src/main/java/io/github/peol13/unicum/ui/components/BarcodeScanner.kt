package io.github.peol13.unicum.ui.components

import io.github.peol13.unicum.i18n.tr

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import io.github.peol13.unicum.ui.theme.UnicumBackground
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import androidx.compose.runtime.rememberUpdatedState
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import io.github.peol13.unicum.ui.theme.UnicumType

/** Schermata della fotocamera che legge un codice a barre (EAN/UPC) e lo restituisce una sola volta. */
@Composable
fun BarcodeScannerDialog(onCode: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // Conteggio anonimo: solo che la scansione è riuscita, mai il codice
    val onCode: (String) -> Unit = { code -> io.github.peol13.unicum.data.AnonCount.action("codice-a-barre"); onCode(code) }
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var denied by remember { mutableStateOf(false) }
    // Fotocamera che non parte (nessuna fotocamera, ML Kit o CameraX che non si avviano): messaggio, non crash
    var cameraError by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        denied = !it
    }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }
    // Permesso dato dalle impostazioni di Android e poi tornati qui: si riprende senza riaprire la scansione
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && !granted &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            ) { granted = true; denied = false }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.95f).height(520.dp),
            shape = RoundedCornerShape(28.dp),
            color = UnicumBackground
        ) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    Text(
                        tr("Scansiona il codice a barre"), color = UnicumDark, style = UnicumType.Heading,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.fillMaxWidth().padding(end = 40.dp).align(Alignment.CenterStart)
                    )
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, tr("Chiudi"), tint = UnicumDark) }
                }
                Spacer(Modifier.height(10.dp))
                val error = cameraError
                if (granted && error != null) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(error, color = UnicumDark.copy(alpha = .7f), style = UnicumType.Body, textAlign = TextAlign.Center)
                    }
                } else if (granted) {
                    Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.Black)) {
                        CameraPreview(onCode, onError = { cameraError = it })
                        Box(
                            Modifier.align(Alignment.Center).fillMaxWidth(0.8f).height(130.dp)
                                .border(2.dp, UnicumPrimary, RoundedCornerShape(16.dp))
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        tr("Inquadra il codice del prodotto: si legge da solo."),
                        color = UnicumDark.copy(alpha = .6f), style = UnicumType.Detail,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                if (denied) tr("Serve il permesso della fotocamera per scansionare. Puoi concederlo dalle impostazioni dell'app.")
                                else tr("Attendo il permesso della fotocamera…"),
                                color = UnicumDark.copy(alpha = .7f), style = UnicumType.Body, textAlign = TextAlign.Center
                            )
                            // Con "Non chiedere più" Android non mostra più la richiesta: si apre la pagina dell'app
                            if (denied) {
                                Spacer(Modifier.height(16.dp))
                                UnicumButton(tr("Apri le impostazioni"), onClick = {
                                    runCatching {
                                        context.startActivity(
                                            android.content.Intent(
                                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                android.net.Uri.fromParts("package", context.packageName, null)
                                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
@Composable
private fun CameraPreview(onCode: (String) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    // Se ML Kit non si avvia (successo nella 1.2.0 per colpa di R8) si mostra un messaggio invece di chiudere l'app
    val scanner = remember {
        runCatching {
            BarcodeScanning.getClient(
                BarcodeScannerOptions.Builder()
                    .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E)
                    .build()
            )
        }.onFailure { android.util.Log.e("UnicumScanner", "ML Kit non disponibile", it) }.getOrNull()
    }
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    // L'analisi gira su un altro thread: il flag atomico garantisce che il codice arrivi una volta sola
    val done = remember { AtomicBoolean(false) }
    val currentOnCode by rememberUpdatedState(onCode)
    val currentOnError by rememberUpdatedState(onError)
    val unavailable = tr("La scansione non è disponibile su questo telefono. Cerca il prodotto per nome.")

    DisposableEffect(lifecycleOwner) {
        // Scansione chiusa prima che la fotocamera fosse pronta: niente fotocamera accesa dopo
        val disposed = AtomicBoolean(false)
        if (scanner == null) {
            currentOnError(unavailable)
            return@DisposableEffect onDispose { executor.shutdown() }
        }
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (disposed.get()) return@addListener
            // Su alcuni telefoni CameraX non si avvia (servizio della fotocamera occupato o assente): era un crash
            val provider = runCatching { future.get() }.getOrElse {
                android.util.Log.e("UnicumScanner", "CameraX non avviato", it)
                currentOnError(unavailable)
                return@addListener
            }
            // Tablet e Chromebook senza fotocamera posteriore: quella frontale
            val selector = when {
                runCatching { provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false) -> CameraSelector.DEFAULT_BACK_CAMERA
                runCatching { provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false) -> CameraSelector.DEFAULT_FRONT_CAMERA
                else -> {
                    currentOnError(tr("Non trovo una fotocamera su questo dispositivo. Cerca il prodotto per nome."))
                    return@addListener
                }
            }
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(executor) { proxy ->
                val media = proxy.image
                if (media == null || done.get()) {
                    proxy.close()
                } else {
                    scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                        .addOnSuccessListener { codes ->
                            val value = codes.firstNotNullOfOrNull { it.rawValue }
                            if (value != null && done.compareAndSet(false, true)) currentOnCode(value)
                        }
                        .addOnCompleteListener { proxy.close() }
                }
            }
            runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            }.onFailure {
                android.util.Log.e("UnicumScanner", "fotocamera non collegata", it)
                currentOnError(unavailable)
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            disposed.set(true)
            // Solo se il provider è già pronto: get() su uno ancora in avvio bloccherebbe il thread principale
            if (future.isDone) runCatching { future.get().unbindAll() }
            scanner.close()
            executor.shutdown()
        }
    }
    AndroidView({ previewView }, Modifier.fillMaxSize())
}
