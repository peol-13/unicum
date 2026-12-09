package io.github.peol13.unicum.data

import io.github.peol13.unicum.i18n.tk

/**
 * Le novità di ogni versione, mostrate una volta dopo l'aggiornamento (finestra nella Home) e dal
 * Profilo → Informazioni. Testi in italiano con [tk]: si traducono quando si mostrano.
 * A ogni release: una voce in cima a [releases] con la versione uguale a `versionName`.
 */
object WhatsNew {
    data class Release(val version: String, val items: List<String>)

    val releases = listOf(
        Release(
            "1.4.0", listOf(
                tk("Pasti della settimana: nel Riepilogo scrivi cosa mangerai, giorno per giorno, e hai la lista della spesa."),
                tk("Diario nuovo: il mese a colpo d'occhio e, sotto, la linea del giorno."),
                tk("Backup sul cloud: entra con Google e i tuoi dati si salvano da soli, cifrati. Senza account tutto il resto funziona come prima."),
                tk("Unica sta arrivando: il segno al centro della barra è il suo posto."),
                tk("\"Prendi dal piano\": registrando un pasto, nel Diario o nella ricerca, i cibi del piano entrano con un tocco."),
                tk("Lista della spesa della settimana e copia del piano (o di quello che hai mangiato) dalla settimana scorsa."),
                tk("Il programma di allenamento si modifica nell'app: sposta una seduta, cambia tipo, km o struttura. Le modifiche dell'app vincono su Notion."),
                tk("Segna una seduta come fatta scegliendo l'allenamento giusto, anche fatta un altro giorno o senza orologio."),
                tk("Il Registro corse di Notion non serve più: RPE, tipo e note si scrivono nell'app (quelli già letti restano)."),
                tk("Ciclo: una card in fondo alla Home con la fase di oggi, quando arriva il prossimo ciclo e la finestra fertile, anche con la pillola. Si accende dal Profilo."),
                tk("Nel Diario i giorni del ciclo passati, e nella pagina del ciclo come cambiano HRV, sonno, temperatura e allenamenti in ogni fase."),
                tk("Prendere peso: tra gli obiettivi ora c'è anche il surplus di calorie, e linea, statistiche e consigli si adattano."),
                tk("Obiettivi di corsa in montagna: se vuoi aggiungi il dislivello, e la stima ne tiene conto."),
                tk("Profilo e impostazioni ora sono nel pallino in alto a destra."),
                tk("Nella card Acqua e caffeina: \"Altro…\" anche per l'acqua, solo bevande con caffeina nell'altro e, nei dettagli, ml e caffeina delle quantità fisse modificabili.")
            )
        ),
        Release(
            "1.3.0", listOf(
                tk("Peso e grasso a mano: nei dettagli di Peso e composizione il + aggiunge una misurazione, che va anche in Health Connect per le altre app."),
                tk("Acqua e caffeina: una card nella Home con i pulsanti rapidi e quanta caffeina avrai ancora in corpo all'ora di dormire."),
                tk("Curva della caffeina nei dettagli: fino a che ora va bene un altro caffè e come caffeina e acqua si legano a sonno, HRV e corse."),
                tk("Obiettivo dell'acqua che sale con gli allenamenti del giorno, e nella pagina di ogni allenamento quanta acqua bere dopo."),
                tk("Promemoria acqua: se sei indietro con l'obiettivo una notifica ti ricorda di bere, e da lì segni un bicchiere o una bottiglietta."),
                tk("Vitamine e minerali: ferro, calcio, potassio, magnesio e vitamine C e A degli alimenti, sommati nel Diario."),
                tk("Prodotti di marca del tuo paese: la ricerca online mostra prima quelli venduti dove vivi, poi il resto del mondo."),
                tk("Codice a barre non trovato? Crei tu l'alimento e la prossima scansione lo riconosce. E un prodotto con valori sbagliati si corregge."),
                tk("Registrando un pasto trovi subito i pasti salvati e gli alimenti che mangi più spesso in quel pasto."),
                tk("Parziali divisi come la seduta del giorno nel programma, anche con allunghi scritti a parole; i km restano nella loro scheda."),
                tk("RPE, tipo e note del Registro di Notion ora si salvano anche nell'app: entrano nel backup e restano se scolleghi Notion."),
                tk("Più stabile: corretta la chiusura dell'app all'apertura dello scanner e in altri casi rari.")
            )
        ),
        Release(
            "1.2.0", listOf(
                tk("Database dei cibi migliorato: ricerca più precisa, anche con errori di battitura o nomi al plurale."),
                tk("Nei Parziali puoi scrivere giri liberi o le ripetute: i giri seguono il programma quando il ritmo lo conferma."),
                tk("Parziali anche da 5 km, per le corse sopra i 10 km."),
                tk("Prontezza all'allenamento: una percentuale accanto al recupero, calcolata sull'HRV rispetto alla notte prima.")
            )
        ),
        Release(
            "1.1.0", listOf(
                tk("Pesi e corpo libero negli Allenamenti: sedute con esercizi, serie e carichi, e i kg di ogni esercizio nel tempo."),
                tk("Registrare un pasto è più veloce: il + aggiunge al volo, la quantità si sceglie in un foglio a parte e il pasto sta in una barra in basso."),
                tk("Copia un pasto in un altro giorno dal Diario (o \"Ripeti da ieri\"), e \"Ripristina\" dopo un'eliminazione."),
                tk("Primo avvio più chiaro: lingua, collegamento a Health Connect, una guida rapida alle funzioni principali e la card \"Primi passi\" nella Home."),
                tk("Alimenti e porzioni tradotti, e unità imperiali (lb, ft) per peso, altezza e carichi."),
                tk("Giornate complete: le medie e il peso stimato contano solo i giorni registrati per intero."),
                tk("Il lunedì una notifica con il riepilogo della settimana appena finita."),
                tk("Un avviso nella Home quando esce una nuova versione.")
            )
        ),
        Release(
            "1.0.2", listOf(
                tk("L'app parla inglese, spagnolo, francese, tedesco e portoghese."),
                tk("Più stabile in molte schermate.")
            )
        ),
        Release(
            "1.0.1", listOf(
                tk("Statistiche d'uso anonime, solo se dici sì."),
                tk("Import dei PDF più preciso.")
            )
        )
    )

    /** La versione senza suffissi ("1.1.0-debug" → "1.1.0"). */
    fun core(version: String): String = version.substringBefore('-').substringBefore('+').trim()

    /** Le novità della versione installata, se ci sono. */
    fun forVersion(version: String): Release? = releases.firstOrNull { it.version == core(version) }
}
