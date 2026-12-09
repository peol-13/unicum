package io.github.peol13.unicum.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.peol13.unicum.data.AccountStore
import io.github.peol13.unicum.data.UnicaConsent
import io.github.peol13.unicum.i18n.tr
import io.github.peol13.unicum.ui.components.CardHeader
import io.github.peol13.unicum.ui.components.DeleteRed
import io.github.peol13.unicum.ui.components.UnicumButton
import io.github.peol13.unicum.ui.components.UnicumCard
import io.github.peol13.unicum.ui.components.UnicumDialog
import io.github.peol13.unicum.ui.components.unicumFieldColors
import io.github.peol13.unicum.ui.theme.UnicumDark
import io.github.peol13.unicum.ui.theme.UnicumOnPrimary
import io.github.peol13.unicum.ui.theme.UnicumPrimary
import io.github.peol13.unicum.ui.theme.UnicumType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import io.github.peol13.unicum.ui.theme.UnicumAccent

/**
 * In cima al Profilo, sopra a tutto: senza account il tasto "Accedi o registrati", con l'account una riga con
 * l'email. Tutte e due aprono la pagina Account.
 */
@Composable
internal fun AccountEntry(onOpen: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        AccountStore.init(context)
        AccountStore.refresh(context)
    }
    val email = AccountStore.email
    if (email == null) {
        UnicumButton(tr("Accedi o registrati"), onClick = onOpen)
    } else {
        UnicumCard(onClick = onOpen) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(40)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(AccountStore.profile.fullName.ifBlank { tr("Account") }, color = UnicumDark, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(email, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption, maxLines = 1)
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = UnicumDark.copy(alpha = .4f))
            }
        }
    }
}

/** Foto del profilo in un cerchio (o l'icona se non c'è). */
@Composable
private fun Avatar(size: Int) {
    val photo = AccountStore.photo
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(UnicumAccent.copy(alpha = .35f)),
        contentAlignment = Alignment.Center
    ) {
        if (photo != null) {
            androidx.compose.foundation.Image(
                bitmap = photo.asImageBitmap(), contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.size(size.dp)
            )
        } else Icon(Icons.Rounded.AccountCircle, null, tint = UnicumPrimary, modifier = Modifier.size((size * 0.6f).dp))
    }
}

/** Profilo → Account: accesso/registrazione con codice per email, oppure l'account in uso. */
@Composable
internal fun AccountPage() {
    val context = LocalContext.current
    LaunchedEffect(Unit) { AccountStore.init(context) }
    if (AccountStore.signedIn) {
        SignedInCard()
    } else {
        GoogleSignInCard()
        // Accesso con codice per email: scritto e provato, spento finché non c'è un dominio per mandare le email
        if (EMAIL_LOGIN) {
            Spacer(Modifier.height(14.dp))
            EmailSignInCard()
        }
    }
}

private const val EMAIL_LOGIN = false

@Composable
private fun GoogleSignInCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    UnicumCard {
        CardHeader(Icons.AutoMirrored.Rounded.Login, tr("Accedi o registrati"))
        Spacer(Modifier.height(8.dp))
        Text(
            tr("Con un account UNICUM hai il backup automatico sul cloud (una copia al giorno, cifrata) e potrai usare l'AI. Il resto dell'app funziona anche senza. Entra con il tuo account Google: se non hai ancora un account UNICUM si crea da solo. Di Google usiamo solo la tua email."),
            color = UnicumDark.copy(alpha = .75f), style = UnicumType.Detail, lineHeight = 19.sp
        )
        Spacer(Modifier.height(14.dp))
        problem?.let { Text(it, color = DeleteRed, style = UnicumType.Detail, modifier = Modifier.padding(bottom = 8.dp)) }
        UnicumButton(
            if (busy) tr("Controllo…") else tr("Continua con Google"),
            enabled = !busy,
            onClick = {
                busy = true
                problem = null
                scope.launch {
                    try {
                        AccountStore.signInWithGoogle(context)
                    } catch (e: AccountStore.AccountException) {
                        problem = e.message
                    }
                    busy = false
                }
            }
        )
    }
}

@Composable
private fun EmailSignInCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var email by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var codeSent by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var wait by remember { mutableIntStateOf(0) }

    // Conto alla rovescia prima di poter chiedere un altro codice
    LaunchedEffect(wait) {
        if (wait > 0) {
            delay(1000)
            wait -= 1
        }
    }

    fun send() {
        busy = true
        problem = null
        scope.launch {
            try {
                wait = AccountStore.requestCode(context, email)
                codeSent = true
                code = ""
            } catch (e: AccountStore.AccountException) {
                problem = e.message
                if (e.retryIn in 1..120) wait = e.retryIn
            }
            busy = false
        }
    }

    UnicumCard {
        CardHeader(Icons.AutoMirrored.Rounded.Login,tr("Accedi o registrati"))
        Spacer(Modifier.height(8.dp))
        Text(
            tr("Ti serve un account solo per il backup sul cloud e per l'AI. Il resto di UNICUM funziona anche senza. Scrivi la tua email: ti mandiamo un codice di 6 cifre, e se non hai ancora un account si crea da solo."),
            color = UnicumDark.copy(alpha = .75f), style = UnicumType.Detail, lineHeight = 19.sp
        )
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = email,
            onValueChange = { email = it.take(120); if (codeSent) { codeSent = false; code = "" } },
            label = { Text(tr("Email")) },
            singleLine = true,
            enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            textStyle = UnicumType.Body,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
            colors = unicumFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        if (!codeSent) {
            Spacer(Modifier.height(12.dp))
            problem?.let { Text(it, color = DeleteRed, style = UnicumType.Detail, modifier = Modifier.padding(bottom = 8.dp)) }
            UnicumButton(
                if (busy) tr("Invio…") else tr("Invia il codice"),
                enabled = !busy && email.contains('@') && wait == 0,
                onClick = { send() }
            )
            if (wait > 0) Text(tr("Puoi chiederne un altro tra %d s", wait), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption, modifier = Modifier.padding(top = 6.dp))
        } else {
            Spacer(Modifier.height(10.dp))
            Text(
                tr("Ti abbiamo scritto a %s. Il codice vale 10 minuti: guarda anche nella posta indesiderata.", email.trim()),
                color = UnicumDark.copy(alpha = .75f), style = UnicumType.Detail, lineHeight = 19.sp
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = code,
                onValueChange = { v -> code = v.filter { it.isDigit() }.take(6) },
                label = { Text(tr("Codice di 6 cifre")) },
                singleLine = true,
                enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                textStyle = UnicumType.Body.copy(letterSpacing = 6.sp, textAlign = TextAlign.Center),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                colors = unicumFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            problem?.let { Text(it, color = DeleteRed, style = UnicumType.Detail, modifier = Modifier.padding(bottom = 8.dp)) }
            UnicumButton(
                if (busy) tr("Controllo…") else tr("Entra"),
                enabled = !busy && code.length == 6,
                onClick = {
                    busy = true
                    problem = null
                    scope.launch {
                        try {
                            AccountStore.verify(context, email, code)
                        } catch (e: AccountStore.AccountException) {
                            problem = e.message
                        }
                        busy = false
                    }
                }
            )
            TextButton(
                onClick = { send() },
                enabled = !busy && wait == 0,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (wait > 0) tr("Rimanda il codice tra %d s", wait) else tr("Rimanda il codice"),
                    color = if (wait > 0) UnicumDark.copy(alpha = .4f) else UnicumPrimary
                )
            }
        }
    }
}

@Composable
private fun SignedInCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    UnicumCard {
        CardHeader(Icons.Rounded.AccountCircle, tr("Il tuo account"))
        Spacer(Modifier.height(8.dp))
        Text(AccountStore.email.orEmpty(), color = UnicumDark, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            tr("Con l'account hai il backup sul cloud, automatico (una copia al giorno, vedi Profilo → Backup dei dati), e potrai usare l'AI."),
            color = UnicumDark.copy(alpha = .75f), style = UnicumType.Detail, lineHeight = 19.sp
        )
    }
    Spacer(Modifier.height(14.dp))
    ProfileCard()
    Spacer(Modifier.height(14.dp))
    problem?.let { Text(it, color = DeleteRed, style = UnicumType.Detail, modifier = Modifier.padding(bottom = 8.dp)) }
    if (UnicaConsent.granted(context)) {
        // Il consenso a mandare i dati a Unica si ritira da qui, quando si vuole (l'informativa lo promette)
        TextButton(
            onClick = {
                busy = true
                problem = null
                scope.launch {
                    try {
                        UnicaConsent.withdraw(context)
                    } catch (e: AccountStore.AccountException) {
                        problem = e.message
                    }
                    busy = false
                }
            },
            enabled = !busy, modifier = Modifier.fillMaxWidth()
        ) { Text(tr("Ritira il consenso a Unica"), color = UnicumPrimary) }
    }
    UnicumButton(
        if (busy) tr("Esco…") else tr("Esci da questo telefono"),
        enabled = !busy,
        onClick = {
            busy = true
            scope.launch {
                AccountStore.signOut(context)
                busy = false
            }
        }
    )
    TextButton(onClick = { confirmDelete = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        Text(tr("Elimina l'account"), color = DeleteRed)
    }

    if (confirmDelete) UnicumDialog(onDismiss = { confirmDelete = false }) {
        Text(tr("Eliminare l'account?"), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
        Text(
            tr("Il server cancella il tuo account e tutto quello che c'è collegato. I dati dell'app sul telefono restano."),
            color = UnicumDark, style = UnicumType.Detail
        )
        UnicumButton(tr("Elimina"), onClick = {
            confirmDelete = false
            busy = true
            problem = null
            scope.launch {
                try {
                    AccountStore.deleteAccount(context)
                } catch (e: AccountStore.AccountException) {
                    problem = e.message
                }
                busy = false
            }
        })
        TextButton(onClick = { confirmDelete = false }) { Text(tr("Annulla"), color = UnicumPrimary) }
    }
}

/** Nome, cognome, data di nascita e foto: tutti facoltativi, salvati sull'account. */
@Composable
private fun ProfileCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = AccountStore.profile
    var first by rememberSaveable(saved.firstName) { mutableStateOf(saved.firstName.orEmpty()) }
    var last by rememberSaveable(saved.lastName) { mutableStateOf(saved.lastName.orEmpty()) }
    var birth by rememberSaveable(saved.birthDate) { mutableStateOf(saved.birthDate.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val changed = first.trim() != saved.firstName.orEmpty() || last.trim() != saved.lastName.orEmpty() || birth != saved.birthDate.orEmpty()

    val pickPhoto = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        message = null
        scope.launch {
            try {
                AccountStore.setPhoto(context, uri)
            } catch (e: AccountStore.AccountException) {
                message = e.message
            } catch (e: Exception) {
                message = tr("Non riesco a leggere questa foto")
            }
            busy = false
        }
    }

    UnicumCard {
        CardHeader(Icons.Rounded.AccountCircle, tr("Il tuo profilo"))
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(72)
            Spacer(Modifier.width(14.dp))
            Column {
                TextButton(
                    enabled = !busy,
                    onClick = { pickPhoto.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                ) { Text(if (AccountStore.photo == null) tr("Aggiungi una foto") else tr("Cambia foto"), color = UnicumPrimary) }
                if (AccountStore.photo != null) TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            try { AccountStore.removePhoto(context) } catch (e: AccountStore.AccountException) { message = e.message }
                            busy = false
                        }
                    }
                ) { Text(tr("Togli la foto"), color = UnicumDark.copy(alpha = .6f)) }
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = first, onValueChange = { first = it.take(60) }, label = { Text(tr("Nome")) }, singleLine = true,
            enabled = !busy, shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), colors = unicumFieldColors(),
            keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = last, onValueChange = { last = it.take(60) }, label = { Text(tr("Cognome")) }, singleLine = true,
            enabled = !busy, shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), colors = unicumFieldColors(),
            keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        val birthLabel = runCatching { java.time.LocalDate.parse(birth) }.getOrNull()?.format(
            java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG).withLocale(io.github.peol13.unicum.i18n.I18n.locale)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Data di nascita"), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption)
                Text(birthLabel ?: tr("Non indicata"), color = UnicumDark, style = UnicumType.Body)
            }
            TextButton(enabled = !busy, onClick = { showPicker = true }) { Text(tr("Scegli"), color = UnicumPrimary) }
            if (birth.isNotEmpty()) TextButton(enabled = !busy, onClick = { birth = "" }) { Text(tr("Togli"), color = UnicumDark.copy(alpha = .6f)) }
        }
        message?.let { Text(it, color = DeleteRed, style = UnicumType.Detail, modifier = Modifier.padding(top = 6.dp)) }
        Spacer(Modifier.height(10.dp))
        UnicumButton(
            if (busy) tr("Salvo...") else tr("Salva"),
            enabled = !busy && changed,
            onClick = {
                busy = true
                message = null
                scope.launch {
                    try { AccountStore.saveProfile(context, first, last, birth) } catch (e: AccountStore.AccountException) { message = e.message }
                    busy = false
                }
            }
        )
    }
    if (showPicker) {
        val today = java.time.LocalDate.now()
        io.github.peol13.unicum.ui.components.UnicumDatePickerDialog(
            initial = runCatching { java.time.LocalDate.parse(birth) }.getOrNull() ?: today.minusYears(25),
            onDismiss = { showPicker = false },
            onPick = { birth = it.toString() },
            min = java.time.LocalDate.of(1900, 1, 1), max = today
        )
    }
}

/** Dopo l'accesso: nome, cognome e data di nascita sono obbligatori (la foto no, si aggiunge dal Profilo). */
@Composable
fun ProfileRequiredDialog() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(AccountStore.signedIn) {
        AccountStore.init(context)
        if (AccountStore.signedIn) AccountStore.refresh(context)
    }
    if (!AccountStore.signedIn || !AccountStore.profileKnown || AccountStore.profileComplete) return
    val saved = AccountStore.profile
    var first by rememberSaveable { mutableStateOf(saved.firstName.orEmpty()) }
    var last by rememberSaveable { mutableStateOf(saved.lastName.orEmpty()) }
    var birth by rememberSaveable { mutableStateOf(saved.birthDate.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val birthDate = runCatching { java.time.LocalDate.parse(birth) }.getOrNull()
    val ok = first.isNotBlank() && last.isNotBlank() && birthDate != null

    UnicumDialog(onDismiss = {}) {
        Text(tr("Completa il tuo profilo"), color = UnicumDark, style = UnicumType.Heading, fontWeight = FontWeight.SemiBold)
        Text(
            tr("Per finire di creare l'account servono nome, cognome e data di nascita. La foto è facoltativa: si aggiunge dopo, da Profilo → Account."),
            color = UnicumDark.copy(alpha = .75f), style = UnicumType.Detail, lineHeight = 19.sp
        )
        OutlinedTextField(
            value = first, onValueChange = { first = it.take(60) }, label = { Text(tr("Nome")) }, singleLine = true, enabled = !busy,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), colors = unicumFieldColors(),
            keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = last, onValueChange = { last = it.take(60) }, label = { Text(tr("Cognome")) }, singleLine = true, enabled = !busy,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), colors = unicumFieldColors(),
            keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Data di nascita"), color = UnicumDark.copy(alpha = .6f), style = UnicumType.Caption)
                Text(
                    birthDate?.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG).withLocale(io.github.peol13.unicum.i18n.I18n.locale))
                        ?: tr("Non indicata"),
                    color = UnicumDark, style = UnicumType.Body
                )
            }
            TextButton(enabled = !busy, onClick = { showPicker = true }) { Text(tr("Scegli"), color = UnicumPrimary) }
        }
        problem?.let { Text(it, color = DeleteRed, style = UnicumType.Detail) }
        UnicumButton(
            if (busy) tr("Salvo...") else tr("Continua"), enabled = ok && !busy,
            onClick = {
                busy = true
                problem = null
                scope.launch {
                    try { AccountStore.saveProfile(context, first, last, birth) } catch (e: AccountStore.AccountException) { problem = e.message }
                    busy = false
                }
            }
        )
        TextButton(enabled = !busy, onClick = { scope.launch { AccountStore.signOut(context) } }, modifier = Modifier.fillMaxWidth()) {
            Text(tr("Esci dall'account"), color = UnicumDark.copy(alpha = .6f))
        }
    }
    if (showPicker) {
        val today = java.time.LocalDate.now()
        io.github.peol13.unicum.ui.components.UnicumDatePickerDialog(
            initial = birthDate ?: today.minusYears(25), onDismiss = { showPicker = false },
            onPick = { birth = it.toString() }, min = java.time.LocalDate.of(1900, 1, 1), max = today
        )
    }
}
