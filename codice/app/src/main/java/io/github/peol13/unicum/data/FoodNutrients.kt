package io.github.peol13.unicum.data

/**
 * Fibre, zuccheri, sale e micronutrienti degli alimenti del catalogo ([FoodDatabase]), per 100 g di parte edibile.
 *
 * Fonte: CREA Alimenti e Nutrizione, Tabelle di composizione degli alimenti (alimentinutrizione.it, aggiornamento
 * dicembre 2019); la fonte va citata (NOTICE.md, crediti dell'app). Importati il 28/11/2026 con uno script dalle
 * schede: per ogni alimento del catalogo la scheda più vicina (codice CREA nella seconda colonna; per le voci con
 * kcal e macro di altre fonti è lo stesso alimento in CREA, es. "Bistecca di manzo" = vitellone, lombata, crudo).
 * Sale = sodio × 2,5. "tr" (tracce) = 0. Zuccheri al massimo 100 g (CREA li esprime come monosaccaridi: 104,5 g
 * per lo zucchero da tavola). Campo vuoto = la scheda non ha il dato, e resta non noto (null), mai 0.
 * Gli alimenti senza scheda (marche, prodotti che il CREA non ha: tofu, skyr, semi…) non compaiono qui.
 *
 * Ogni riga: nome | codice CREA | fibre g | zuccheri g | sale g | ferro mg | calcio mg | potassio mg | magnesio mg |
 * vitamina C mg | vitamina A µg RE. Il nome deve essere uguale a quello di [FoodDatabase] (lo controlla FoodCatalogTest).
 */
internal object FoodNutrients {

    class Values(
        val creaCode: String,
        val fiber: Float?,
        val sugars: Float?,
        val salt: Float?,
        val micros: Micros?
    )

    val byName: Map<String, Values> by lazy {
        RAW.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.associate { line ->
            val p = line.split('|')
            fun f(i: Int): Float? = p.getOrNull(i)?.takeIf { it.isNotEmpty() }?.toFloat()
            p[0] to Values(
                creaCode = p[1], fiber = f(2), sugars = f(3), salt = f(4),
                micros = Micros(
                    ironMg = f(5), calciumMg = f(6), potassiumMg = f(7), magnesiumMg = f(8),
                    vitaminCMg = f(9), vitaminAUg = f(10)
                ).orNullIfEmpty()
            )
        }
    }

    private const val RAW = """
Pasta secca|000800|1.7|2.2|0.01|1.4|22|192|51|0|0
Pasta integrale secca|000850|7.1|3|0.028|2.7||330|100||
Pasta di semola cotta|000805|0.9|1.1|0.005|1.1|21|115|24|0|0
Pasta all'uovo secca|000870|3.2|2|0.043|2.1|22|164||0|35
Spaghetti secchi|000800|1.7|2.2|0.01|1.4|22|192|51|0|0
Penne secche|000800|1.7|2.2|0.01|1.4|22|192|51|0|0
Fusilli secchi|000800|1.7|2.2|0.01|1.4|22|192|51|0|0
Gnocchi di patate|006590|1.9|1.4|0.022|0.6|14|310|18|6|
Riso bianco crudo|000100|1|0.2|0.013|0.8|24|92|20|0|0
Riso basmati crudo|000130|1.3|1.1|0|0.8|5|114|32|0|0
Riso integrale crudo|000110|1.9|1.2|0.022|1.6|32|214||0|0
Riso bianco cotto|000105|0.2|0.1|0.003|0.2|10|28|9|0|0
Riso integrale cotto|000115|0.8|0.4|0.007|0.5|12|70||0|0
Couscous secco|000045|4.5|2.7|0.025|1.9|24|247|52|0|0
Quinoa cruda|000096|12.2|5.3|0|3.6|46|655|189|0|0
Orzo perlato crudo|000090|9.2|1.5|0.007|1.1|21|179|46|0|0
Farro perlato crudo|000020|6.5|2.4|0.025|1.9|35|407|112|0|0
Avena fiocchi|003030|8.3|0.6||5.2|54|||0|0
Muesli|003040|6.4|26.2|0.95|5.6|110|440||0|0
Corn flakes|003020|2.8|10.4|1.25|2.8|74|99|14|0|28
Farina 00|000220|2.2|1.7|0.007|0.7|17|126||0|0
Farina integrale|000240|8.4|2.1|0.007|3|28|337||0|0
Polenta istantanea secca|000075|6.2|0.6|0.013|0.4|7|34|15|0|11
Polenta cotta|000076|0.9|0.2|0.228|0.1|3|16|2|0|4
Pane bianco|000530|3.8|2|0.733|0.7|17|||0|0
Pane integrale|000550|6.5|2|1.278|2.5|25|198||0|0
Pane di segale|000510|4.6|1.8|1.45|2.5|80|190||0|0
Grissini|002000|3.5|2.2||2.3|13|||0|0
Crackers|001020|2.8|0||||||0|
Fette biscottate|001500|3.5|2.2||3.8|55|||0|0
Patate crude|006500|1.8|1|0.018|0.6|10|570|28|16|3
Patate bollite|006515|1.3|0.4|0.018|0.4|5|280||6|0
Patate al forno|006511|1.8|0.6|0.022|0.7|8|570||8|0
Patate fritte|006517|2.2|0.6|0.03|0.8|11|660||9|0
Mais in scatola|000070|1.4|5.3|0.675|0.5|4|220||7|24
Pizza margherita|PC0001|2.7|0.9|1.66|1.2|163|133|22|5|152
Petto di pollo crudo|106500|0|0|0.083|0.4|4|370|32|0|0
Petto di pollo cotto|106506|0|0|0.115|0.6|5|497|40|0|0
Coscia di pollo con pelle|106600|0|0|0.177|0.8|10|277|21|0|0
Petto di tacchino|106850|0|0|0.13|0.8|8|382|32|0|0
Fesa di tacchino cotta|106856|0|0|0.17|1.5|11|457|39|0|0
Manzo magro|101160|0|0|0.103|1.8|4|342|18|0|0
Macinato di manzo|101120|0|0|0.107|1.3|10|291|17|0|0
Bistecca di manzo|101190|0|0|0.11|1.4|4|333|18|0|0
Filetto di manzo|101170|0|0|0.103|1.9|4|330|20|0|0
Vitello fettina|101520|0|0|0.223|2.3|14|360|25|0|0
Maiale lonza|105210|0|0|0.182|1.3|7|220||0|0
Salsiccia di maiale|110710|0|0.6|2.75|2.8|20|200||0|0
Prosciutto cotto|110400|0||2.1|0.5|6|311|12|0|0
Prosciutto crudo|110535|0||6|0.8|10|621|22|0|0
Bresaola|110020|0||4|2.6|6|630|26|0|0
Speck|110800|0||4.1|1.4|8|658|27|0|0
Mortadella|110200|0||2.4|1|8|314|13|0|0
Salame|110640|0||3.9|1.2|19|657|21|0|0
Pancetta|110310|0|0|2.54|0.4|10|149|11|0|
Wurstel|110900|0||2.2|1|21|260|10|0|0
Agnello|104020|0|0|0.22|1.7|10|350|20|0|0
Coniglio|107010|0|0|0.168|1|22|360|22|0|
Uova intere|181100|0|0|0.343|1.5|48|133|13|0|225
Albume d'uovo|182010|0|0|0.448|0.1|7|135|12|0|0
Tuorlo d'uovo|183010|0|0|0.107|4.9|116|90|14|0|640
Salmone fresco|122400|0|1|0.245|0.7|27|310||0|13
Salmone affumicato|122410|0|1.2|4.7|0.6|19|420||0|13
Tonno fresco|123500|0|0.1|0.107|1.3|38|410|26|0|450
Tonno al naturale in scatola|123550|0|0|0.84|||280||0|65
Tonno sott'olio sgocciolato|123610|0|0|0.79|1.7|7|301||0|14
Merluzzo|121410|0|0|0.193|0.7|25|320|20|0|0
Nasello|121410|0|0|0.193|0.7|25|320|20|0|0
Orata|121720|0|1||||||0|0
Branzino|123200|0|0.6|0.32|4.1|20|307|29|0|15
Sogliola|123100|0|0.8|0.3|0.8|12|280|19|0|0
Trota|124000|0|0|0.1|2|14|465|25|0|0
Sgombro|123000|0|0.5|0.325|1.2|38|360|21|0|45
Sardine fresche|122700|0|1.5|0.165|1.8|33|630|10|0|28
Acciughe sott'olio|120020|0|0.2|1.2|1.3|44|700||0|58
Gamberi|128100|0|2.9|0.365|1.8|110|266|39|2|2
Calamari|127100|0|0.6|0.463|0.2|144|145|22|0|75
Polpo|127150|0|1.4||1.5|144|233|39|0|25
Cozze|127120|0|0.3|0.725|5.8|88|320|44|0|54
Vongole|127170|0|0|1.478||219|206|83.1|0|3
Latte intero|135010|0|4.9|0.125|0.1|119|150|12|1|37
Latte parzialmente scremato|135020|0|5||0.1|120||11|1|19
Latte scremato|135030|0|5.3|0.13|0.1|125|150|11|1|0
Latte di soia|509010|0|0.8|0.08|0.4|13|120||0|0
Yogurt bianco intero|150010|0|4.3|0.12|0.1|125|170|12|1|38
Yogurt greco 0%|150030|0|4|||||||
Yogurt greco intero|150020|0|2|0.177|0.3|150|150||0|121
Yogurt magro|152000|0|4|0.145|||185||1|
Yogurt alla frutta|150500|1|10.5|||||||
Ricotta vaccina|166820|0|3.5|0.195|0.4|295|119|17|0|128
Mozzarella|164820|0|0.7|0.5|0.4|350|145|10|0|219
Mozzarella di bufala|164810|0|0.4||0.2|210|||0|164
Parmigiano reggiano|166000|0|0|1.5|0.2|1159|102|43|0|430
Grana padano|162410|0|0|1.75|0.1|1165|120|63|0|224
Pecorino|166050|0|0.2|4.5|0.6|607|90|40|0|380
Gorgonzola|162400|0|1|1.5|0.3|401|111|20|0|287
Fontina|162020|0|0.8|1.715|0.3|870||27|0|420
Provolone|166100|0|2|2.15|0.5|720|139|40|0|390
Emmental|161610|0|3.6|1.125|0.3|1145|107||1|343
Scamorza|167200|0|1||0.3|512|||0|352
Feta|162000|0|1.5|3.6|0.2|360|95||0|226
Philadelphia|162050|0|0|0.825|0.1|110|150||0|
Stracchino|167250|0|0||0.3|567|||0|
Fiocchi di latte|170010|0|3.2|0.725|||||0|
Panna da cucina|140400|0|4|||||||
Mascarpone|164800|0|0.3|0.215|0.2|68|53||0|430
Burro|190010|0|1.1|0.018|0|25|15||0|930
Mela|007120|2.6|10|0.005|0.1|2|76||3|
Pera|007260|3.8|8.8|0.005|0.3|11|127|7|4|0
Banana|007510|1.8|14.8|0.003|0.8|7|350||16|45
Arancia|008000|1.6|7.8|0.007|0.2|49|200||50|71
Mandarino|008060|1.7|17.6|0.003|0.3|32|210||42|18
Clementine|008020|1.2|8.7|0.01|0.1|31|130||54|12
Pompelmo|008070|1.6|6.2|0.003|0.3|17|230||40|0
Limone|008030|1.9|2.5|0.005|0.1|14|140||50|0
Fragole|007730|1.6|5.3|0.005|0.8|35|160||54|0
Mirtilli|007760|3.1|10.1|0.005|0.7|41|160||15|13
Lamponi|007740|7.4|6.5|0.007|1|49|220||25|13
More|007750|3.2|8.1|0.005|1.6|36|260||19|2
Ciliegie|007710|1.3|11|0.007|0.6|30|229||11|19
Albicocche|007000|1.5|9.8|0.003|0.5|16|320||13|360
Pesca|007290|1.9|5.8|||||||
Nettarine|007330|1.5|7|||||||
Prugne|007340|1.5|10.5|0.005|0.2|13|190||5|16
Uva|007380|1.5|15.6|0.003|0.4|33|192|7|6|18
Anguria|007040|0.2|3.7|0.007|0.2|7|280||8|37
Melone|007230|0.7|7.4|0.02|0.3|19|333||32|189
Kiwi|007570|2.2|9|0.013|0.5|25|400|12|85|
Ananas|007460|1|10|0.005|0.5|17|250||17|7
Mango|007590|1.6|12.6|0.003|0.5|7|250||28|533
Papaya|007600|2.3|6.9|0.018|0.5|28|140||60|265
Fichi freschi|007050|2|14.2|0.005|0.5|43|270||7|15
Cachi|007090|2.5|16|0.01|0.3|8|170||23|237
Melograno|007100|2.2|15.9|0.018|0.3|0|290||8|15
Avocado|007490|3.3|1.8|0.005|0.6|13|450||18|14
Datteri secchi|007630|8.7|63.1|0.013|2.7|69|750||0|5
Uvetta|007410|5.2|72|0.13|3.3|78|864||0|3
Albicocche secche|007030|6|66.5|0.065|5|67|979||12|1090
Fichi secchi|007070|13|58|0.217|3|186|1010||0|8
Prugne secche|007370|8.4|55|0.02|3.9|59|824||3|19
Succo di frutta|008930|0|14.5||0.3|8||||
Spremuta d'arancia|008010|0|8.2|0.005|0.2|15|180||44|38
Insalata mista|005410|1.5|2.2|0.022|0.8|45|240||6|229
Lattuga|005410|1.5|2.2|0.022|0.8|45|240||6|229
Rucola|005460|0.9|3.9||5.2|309|468||110|742
Spinaci|005700|1.9|0.4|0.25|2.9|78|530|60|54|485
Spinaci cotti|005705|2.3|0.5|0.188|2.2|74|265|36|35|437
Bietole|005080|1.2|1.8|0.025|1|67|196|38|24|263
Cavolo cappuccio|005200|2.6|2.5|0.058|1.1|60|260||47|19
Cavolfiore|005160|2.4|2.4|0.02|0.8|44|350|28|59|50
Broccoli|005110|3.1|3.1|0.03|0.8|28|340||54|2
Zucchine|005730|1.2|1.8|0.003|0.5|18|290|22|11|6
Melanzane|005500|2.6|2.6|0.007|0.2|15|190|13|11|0
Peperoni|005600|1.9|4.2|0.005|0.7|17|210||151|139
Pomodori|006610|2|3.5|0.015|0.3|9|297|10|25|610
Pomodori pelati|006680|0.9|3|0.022|0.2|9|230||18|400
Passata di pomodoro|006670|1.5|3|0.04||16|||8|530
Carote|005150|3.1|7.6|0.238|0.7|44|220|11|4|1148
Cipolle|005300|1|5.7|0.025|0.4|25|140||5|3
Aglio|005000|4.3|1|0.01|1.2|15|310|17|9|1
Cetrioli|005220|0.8|1.8|0.033|0.3|16|140||11|0
Finocchi|005320|2.2|1.5|0.01|0.4|45|394|16|12|2
Sedano|005680|1.6|2.2|0.35|0.5|31|280|16|32|207
Asparagi|005050|2.1|3|0.003|1|24|260||24|13
Carciofi|005120|5.5|1.9|0.333|1|86|376|45|12|18
Fagiolini|004310|2.9|2.4|0.005|0.9|35|280||6|41
Funghi champignon|006000|2.3|0.8|0.013|0.8|6|320|13|3|0
Funghi porcini|006030|2.5|1|0.13|1.2|22|235||3|0
Zucca|005720|5.5|2.5||0.9|20|||9|599
Radicchio|005440|3|1.6|0.025|0.3|36|240||10|0
Barbabietola|005060|2.6|4|0.21|0.4|20|300||7|0
Ravanelli|005670|1.3|1.8|0.147|0.9|39|240||18|0
Piselli freschi|004700|6.3|4|0.003|1.7|45|193||32|64
Minestrone di verdure|905010|2.1||||||||
Fagioli borlotti cotti|004125|6.9|1|0.005|2.3|46|282||0|
Fagioli cannellini cotti|004205|7.8|0.6|0.005|1.7|47|289||0|
Fagioli neri cotti|004105|7.8|1.2||2||||0|
Ceci cotti|004005|5.8|1.3|0.013|2.2|58|302|37|0|4
Ceci secchi|004000|13.6|3.7|0.015|6.4|142|881|130|0|10
Lenticchie cotte|004505|8.3|0.7|0.005|3|29|266|28|0|
Lenticchie secche|004500|13.8|1.8|0.02|8|57|980|83|0|10
Piselli in scatola|004720|5.1|3.9|0.605|1.6|42|130||1|69
Fagioli secchi|004100|17.5|3.5|0.01|8|135|1445|170|3|3
Fave fresche|004400|5|2.2|0.043|1.7|22|200||33|11
Hummus|PE0016|4.6|1.1|1.455|2.3|102|117|56|9|13
Soia gialla secca|004900|11.9|11|0.01|6.9|257|1740||0|
Olio extravergine d'oliva|009210|0|0|0|0.2|0|0||0|36
Olio di semi|009799|0|0|0|0|0|0||0|
Olio di cocco|009620|0|0|0|0|0|0||0|0
Margarina|009100|0|0.4|2||20|5||0|75
Maionese|502760|0|2.1||0.5|18|||0|84
Mandorle|008540|12.7|3.7|0.035|3|240|780|264|0|1
Noci|008570|6.2|3.1|0.005|2.1|83|368|131|0|8
Nocciole|008550|8.1|4.1|0.028|3.3|150|466|160|4|30
Anacardi|008610|3|5.6|0.04|6|45|565|260|0|0
Pistacchi|008600|10.6|4.5|0.003|7.3|131|972|158|2|43
Arachidi|008500|10.9|3.1|0.015|3.5|64|680|175|0|0
Noci pecan|008580|9.4|4.3|0|2.4|61|603|121|1|8
Pinoli|008590|4.5|3.9||2|40|||0|9
Burro di arachidi|009010|6|4.4|0.925|2.5|47|680|18|0|
Crema di nocciole|203500||58.1|0.125|3.6|143|370||0|
Olive verdi|008820|3|1||1.6|64|||0|48
Olive nere|008810|3.9|0.8|0.135|1.6|62|432||0|15
Cioccolato fondente 70%|203020|8|49.7|0.028|5|51|300||0|9
Cioccolato al latte|203010|3.2|50.5|0.3|3|262|420||0|25
Nutella|203500||58.1|0.125|3.6|143|370||0|
Biscotti secchi|000950|2.6|18.5|1.025|0.9|22|140||0|0
Biscotti frollini|000900|1.9|22|0.557|1|30|112||0|0
Cornetto|002500|2.1|10.6|0.875|1.3|9|52||0|
Cornetto vuoto|002510|1.6|1.1|0.975|2|80|140||0|21
Brioche|210060|1|22.5||1.5|23|||0|
Merendina|210060|1|22.5||1.5|23|||0|
Torta margherita|209010|1.4|34.1||2.8|9|||0|0
Crostata alla marmellata|208510||||||||0|0
Gelato alla crema|206100|0|25.7|||||||
Marmellata|204500|2.2|58.7|0.03|1.4|18|100||4|0
Miele|210010|0|80.3|0.028|0.5|5|51|3|1|0
Zucchero|201500|0|100|0.003|0.3|1|2||0|0
Caramelle|202010|0|91.6||0|0|||0|0
Patatine in busta|006570|3.2|1|2.675|1.8|28|1060||27|0
Popcorn|501200|15.1||0.01|2.7|10|301||0|20
Coca Cola|401100|0|10.5|0.02||5|1||0|0
Aranciata|401010|0|10|0|||18|||
Birra|404010|0|3.5|0.025|0|1|35||1|0
Vino rosso|405020|0|0|0.01|1||61||0|0
Vino bianco|405010|0|0|0.01|1|9|61||0|0
Ketchup|502260|0.9|22.9|2.8|0.2|25|590||2|230
Salsa di soia|509020|0|8.3|14.3|2.7|19|360||0|0
Pesto alla genovese|PC0008|1.3|1.8|1.04|1.4|368|321|70|8|278
Ragù di carne|PC0007|0.9|1.9|0.975|1.2|18|511|20|5|262
Sugo al pomodoro|PC0006|1.8|3.6|1.735|0.6|41|461|23|12|530
Besciamella|PC0044|0.9|3.1|0.46|0.1|89|179|8||
Lasagne al forno|PC0048|0.8|1.2|||||||
Pasta al pomodoro|PC0016|1.6|2.2|0.705|0.7|19|207|24|5|215
Pasta alla carbonara|PC0037|1.2|1|1.295|0.6|87|176|16||
Pasta al ragù|PC0017|1.2|1.6|0.495|1|11|275|22|3|132
Hamburger con panino|119030|2||||||||
Kebab|PE0003|0|0|2.123|1.6|22|531|32|0|4
Frittata|PC0011|0|0|0.823|1.6|163|149|18|0|275
Parmigiana di melanzane|PC0042|4.8|4|1.698|0.8|485|384|64||
Alici al forno|PC0029|0.3|2.1|1.45|3.2|165|328|23|5|48
Alici marinate|PC0036|0.1|1.4|0.7|2.5|131|264|18|7|48
Baccalà alla vicentina|PC0004|0.7|0.2|0.723|0.7|204|118|35||
Brasato al Barolo|PC0003|0.6|0.2|1.262|1.9|27|355|26||
Cannolo siciliano|PC0002|2.1|26.1|0.295|1|123|94|24||186
Castagnaccio|PC0005|5.8|16.2|0.688|1.5|74|585|46||
Frittata con prosciutto cotto e formaggio|PC0032|0|0.3|1.39|1.1|274|108|17|0|254
Gateau di patate|PC0043|3.4|1.3|0.555|0.8|172|333|20||
Gnocchi al pesto|PC0024|1.6|1.3|0.675|0.9|148|299|37|3|121
Gnocchi al ragù|PC0023|1.3|1.5|0.755|0.9|16|417|19|3|152
Gnocchi al pomodoro|PC0022|1.8|2.2|1.068|0.6|26|370|20|6|254
Merluzzo in umido|PC0015|0.9|1.7|0.83|0.6|16|321|15|5|
Pan di Spagna|PC0045|1.4|31.2|0.198|1.1|31|97|10||
Pasta aglio, olio e peperoncino|PC0035|1.4|1.2|0.003|0.8|6|41|22|7|32
Pasta al pesto|PC0018|1.5|1.5|0.328|1|118|123|38|2|121
Pasta all'amatriciana|PC0039|2|1.8|1.147|0.6|83|193|16||
Pasta alle vongole|PC0038|1.3|0.8|1.075|1.5|44|142|34||
Pasta burro e parmigiano|PC0034|1.3|1.2|0.08|0.8|64|36|24|0|80
Pasta cacio e pepe|PC0033|1.3|1.4|0.463|0.8|96|41|26|0|49
Pasta e fagioli|PC0010|2.3|1.8|1.41|1.1|29|111|18|1|
Pasta integrale al pomodoro|PC0050|2.7|0.9|0.797|1.1|||41||
Pastiera|PC0046|1.9|26.7|0.25|0.6|60|92|15||
Polenta al ragù|PC0028|0.9|0.8|0.482|0.5|8|184|8|2|92
Polenta al pomodoro|PC0027|1.1|1.1|0.613|0.2|13|130|8|3|138
Pomodori ripieni di riso|PC0041|2.8|0.9|0.625|0.3|16|299|10||
Ravioli burro e salvia|PC0025|1.6|1.4|0.003|0|4|2||0|133
Ravioli al pomodoro|PC0026|1.8|2.3|1.225|0.8|16|150|13|2|
Riso al ragù|PC0020|0.5|1|0.463|0.7|14|257|14|3|124
Riso al pomodoro|PC0019|0.8|1.4|0.652|0.4|22|191|14|4|199
Riso burro e parmigiano|PC0021|0.2|0.1|0.072|0.2|63|31|10|0|62
Risotto alla parmigiana|PC0009|0.7|0.3|1.41|0.2|89|111|18|0|93
Scaloppine di tacchino al limone|PC0013|0.3|0.6|0.585|0.6|7|303|22|6|0
Sogliola al vino bianco|PC0031|0.2|0.3|1.19|0.7|18|321|20|0|97
Spezzatino di manzo al vino rosso|PC0012|0.2|1.5|1.048|2.5|17|317|22|0|0
Spigola al cartoccio|PC0030|0.1|0.9|0.812|4|25|328|27|2|32
Torta di mele|PC0047|1.6|25.1|0.48|0.4|22|107|8||
Trota al forno|PC0014|0.3|0.4|0.748|0.5|41|391|21|2|
Zucchine grigliate|PC0051|1.6|5.5|||||||
Gelato fior di latte|206040|0|20.7||0.4|85|||0|
Gelato alla nocciola|206060|0|25.2|||||||
Gelato al cioccolato|206010|0|25.3|||||||
Gelato stracciatella|206090|0|31.5|||||||
Gelato alla vaniglia|206100|0|25.7|||||||
Gelato al caffè|206020|0|23.9|||245||||
Sorbetto al limone|206800|0|34.2|0.045|0|2|42||0|0
Ghiacciolo|206710|0|36.5||0|0|||12|0
Cono gelato panna e cioccolato|206270|||||103||||
Merendina farcita al cacao|210040|1.9|43.8||1.8|17|180||0|
Panettone|216000|2.1|22.9||3|149|||0|
Savoiardi|215000|1.6|39.3||2|40|||0|0
Torrone|202800|1.9|52||3.5|80||||
Wafer ricoperto di cioccolato|214500||46.8|0.275|1.5|200|330||0|47
Wafer|000990|1.6|26.7|0.175|1.6|73|160||0|0
Yogurt di soia|509030||3.9||||||0|26
Crema di funghi|900210|||0.995|0.2|17|41||0|3
Crema di pomodoro|900410|||0.99|0.3|6|94||5|41
Cacao amaro in polvere|508010||0||14.3|51|||0|7
Cheeseburger|119020|2||||||||
Chicken nuggets|119040|0.9|1.5|||||||
Patatine fritte del fast food|119080|2.7|1.3|||||||
Falafel|PE0004|4.9|0.9|1.693|2.5|45|355|41|0|0
Involtini primavera|PE0006|2.4|4.1|||||||
Maiale in agrodolce|PE0012|0|10.3|||||||
Nachos|PE0002|5.7|0|1.155|1.1|47|201|62|0|0
Pollo alle mandorle|PE0011|0|1.3|||||||
Ravioli cinesi al vapore|PE0008|1.5|2|||||||
Riso alla cantonese|PE0001|1.6|2.6|1.38|0.5|23|121|16|0|0
Spaghetti cinesi saltati|PE0009|1.2|1.4|||||||
Tabulè|PE0017|4.6|1.6|0.288|0.7|14|187|39|9|159
Nuvolette di gamberi|PE0007|0|4.2|||||||
Caciocavallo|160800|0|2.3|2.4|0.3|860|80|20|0|420
Crescenza|160890|0|1.9|0.875|0.1|557|110|20|0|135
Taleggio|167600|0|0.9|2.183|0.1|433|89||0|482
Pecorino romano|166060|0|1.8|4.5||900|||0|480
Brie|160410|0|0.2|1.75|0.8|540|100||0|320
Camembert|160870|0|0.2|1.625|0.2|350|100||0|283
Robiola|166850|0|2.3||||||0|
Ricotta di pecora|166810|0|4.2|0.212|0.3|166|98|15|0|260
Formaggino|162030|0|6|2.5|0.3|430|108||0|370
Edam|161600|0|1.4||||||0|
Cheddar|160880|0|0.5|1.525|0.5|810|120||0|420
Groviera|162420|0|1.5|0.83|0.5|1123|80||0|400
Caciotta|160820|0|1.8|||||30|0|
Formaggio spalmabile light|170510|0|3.1||||||0|224
Coppa|110150|0||4.9|1.3|7|685|27|0|0
Capocollo|110100|0|1.4||1|25|||0|
Cotechino cotto|110195|0||2.2|1.4|14|220|9|0|0
Zampone cotto|110955|0||1.7|1.3|12|132|7|0|0
Soppressata|110740|0|0.9|||||||
Salsiccia cotta in padella|110716|0|0|3.183|4|53|231||0|0
Prosciutto cotto sgrassato|110401|0||2.1|0.5|7|325|13|0|0
Prosciutto crudo sgrassato|110536|0||6.9|0.9|11|683|24|0|0
Paté di fegato|114020|0||1.975|4.1|19|160||0|
Pizza bianca (focaccia)|000700|2.3|2.1|1.973|1.1|20|99|15|0|0
Pizza rossa|000710|2.7|2.9|0.7|0|12|109|17|2|
Pizza al taglio pomodoro e mozzarella|000720|2.5|2.5|1.938|1.5|122|209||2|
Tortellini freschi|000880|1.2|1.3||||||0|
Tortellini cotti|000885|0.6|0.7|||||||
Ravioli freschi|000875|2.2|1.8|||||||
Ravioli cotti|000876|1.6|1.4|||||||
Rosetta (pane)|000560|3.1|7.5|0.792|1|20|103|15|0|0
Panini al latte|000580|1.9|2.7|1.15|1.7|130|170||0|84
Pane azzimo|000600|3.5|1.9||||||0|0
Pangrattato|000570|3.2|5|1|2.1|110|190||0|0
Riso Venere crudo|000140|5.1|2.2|0|1.1|13|280|101|0|0
Riso Venere cotto|000145|2.4|1.6|0.005|0.4|13|120|50|0|0
Riso parboiled crudo|000120|0.5|0.3|0.022|2.9|60|150||0|0
Grano saraceno|000050|10||0.003|4|110|450|||
Miglio|000081|3.1|4.9|0.003|3.5|17|174|160||
Farro perlato cotto|000025|2.1|0.9|0.003|0.6|15|50|23|0|0
Orzo perlato cotto|000095|1.8|1.2|0.005|0.9|16|67|34|0|0
Couscous cotto|000046|2.7|1.3|0.24|0.5|10|84|15|0|0
Quinoa cotta|000097|3.6|3.1|0.01|1.1|21|175|61|0|0
Gnocchi di patate cotti|006591|1.8|1|0.45|0.6|13|286|17|0|
Farina di mais|000260|3.1|1.5|0.003|1.8|6|130||0|67
Biscotti integrali|000910|6|28.8|0.562|1.6|26|280||0|0
Crackers integrali|001030|10|2.1|1.758|||||0|
Fette biscottate integrali|001510|5.4|1.1||||||0|0
Riso soffiato|003050|1|9|0.003|||||0|0
"""
}
