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
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(UnicumAccent.copy(alpha = .35f)),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.AccountCircle, null, tint = UnicumPrimary, modifier = Modifier.size(24.dp)) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(tr("Account"), color = UnicumDark, style = UnicumType.Emphasis, fontWeight = FontWeight.SemiBold)
                    Text(email, color = UnicumDark.copy(alpha = .55f), style = UnicumType.Caption, maxLines = 1)
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = UnicumDark.copy(alpha = .4f))
            }
        }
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
            tr("Ti serve un account solo per il backup sul cloud e per l'AI. Il resto di UNICUM funziona anche senza. Entra con il tuo account Google: se non hai ancora un account UNICUM si crea da solo. Di Google usiamo solo la tua email."),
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
            tr("Con l'account potrai tenere il backup sul cloud e usare l'AI. Per ora hai solo creato l'accesso: non viene caricato nessun dato."),
            color = UnicumDark.copy(alpha = .75f), style = UnicumType.Detail, lineHeight = 19.sp
        )
    }
    Spacer(Modifier.height(14.dp))
    problem?.let { Text(it, color = DeleteRed, style = UnicumType.Detail, modifier = Modifier.padding(bottom = 8.dp)) }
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
