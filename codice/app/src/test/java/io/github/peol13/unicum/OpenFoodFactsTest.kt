package io.github.peol13.unicum

import io.github.peol13.unicum.data.OpenFoodFacts
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenFoodFactsTest {

    // Risposta reale (accorciata) della ricerca "nutella": il primo risultato non ha i valori nutrizionali
    private val sample = """
    {"hits":[
      {"code":"2000000120663","brands":["Ferrero"],"product_name":"nutella"},
      {"code":"0000844112871","brands":["Nutella"],"nutriments":{"carbohydrates_100g":57.5,"energy-kcal_100g":533,"fat_100g":30.9,"proteins_100g":6.3},"product_name":"Nutella"},
      {"code":"3017620422003","brands":["Ferrero","Nutella"],"nutriments":{"carbohydrates_100g":57.5,"energy-kcal_100g":539,"fat_100g":30.9,"proteins_100g":6.3},"product_name":"Nutella"},
      {"code":"18759587","brands":["Nutella"],"nutriments":{"carbohydrates_100g":57.5,"energy-kcal_100g":539,"fat_100g":30.9,"proteins_100g":6.3},"product_name":"Nutella"}
    ],"page":1}
    """.trimIndent()

    @Test
    fun scarta_i_prodotti_senza_valori_nutrizionali() {
        val foods = OpenFoodFacts.parseSearch(sample)
        assertTrue(foods.none { it.barcode == "2000000120663" })
    }

    @Test
    fun unisce_i_doppioni_con_lo_stesso_nome() {
        val foods = OpenFoodFacts.parseSearch(sample)
        // "Nutella" di marca Nutella compare due volte con lo stesso nome: ne resta una
        assertEquals(2, foods.size)
        assertEquals(foods.size, foods.map { it.name.lowercase() }.toSet().size)
    }

    @Test
    fun legge_valori_per_100_grammi_marca_e_codice() {
        val f = OpenFoodFacts.parseSearch(sample).first { it.barcode == "3017620422003" }
        assertEquals(539, f.caloriesPer100g)
        assertEquals(6.3f, f.proteinPer100g, 0.01f)
        assertEquals(57.5f, f.carbsPer100g, 0.01f)
        assertEquals(30.9f, f.fatsPer100g, 0.01f)
        assertEquals("Ferrero", f.brand)
        assertEquals(OpenFoodFacts.CATEGORY, f.category)
    }

    @Test
    fun il_nome_contiene_la_marca_solo_se_manca() {
        assertEquals("Biscotti (Mulino Bianco)", OpenFoodFacts.displayName("biscotti", "Mulino Bianco"))
        assertEquals("Nutella", OpenFoodFacts.displayName("Nutella", "Nutella"))
        assertEquals("Pasta", OpenFoodFacts.displayName("Pasta", null))
    }

    @Test
    fun legge_vitamine_e_minerali_in_grammi_e_li_converte() {
        // Valori reali (Special K): Open Food Facts li scrive in grammi per 100 g
        val json = """{"product":{"product_name":"Special K","nutriments":{"energy-kcal_100g":379,"proteins_100g":8,
            "carbohydrates_100g":84,"fat_100g":1.5,"iron_100g":0.02769,"calcium_100g":0.026,"potassium_100g":0.205,
            "vitamin-c_100g":0.0154,"vitamin-a_100g":0.0003846,"magnesium_100g":42}}}"""
        val m = OpenFoodFacts.parseProduct(json, "38000200748")!!.micros!!
        assertEquals(27.69f, m.ironMg!!, 0.01f)
        assertEquals(26f, m.calciumMg!!, 0.01f)
        assertEquals(205f, m.potassiumMg!!, 0.01f)
        assertEquals(15.4f, m.vitaminCMg!!, 0.01f)
        assertEquals(384.6f, m.vitaminAUg!!, 0.1f)
        assertNull("42 g di magnesio per 100 g è impossibile: scartato", m.magnesiumMg)
    }

    @Test
    fun senza_vitamine_e_minerali_i_micros_sono_null() {
        assertTrue(OpenFoodFacts.parseSearch(sample).all { it.micros == null })
    }

    @Test
    fun converte_i_kilojoule_se_mancano_le_kcal() {
        val json = """{"hits":[{"code":"1","product_name":"Test","nutriments":{"energy_100g":2092,"proteins_100g":10,"carbohydrates_100g":70,"fat_100g":1}}]}"""
        assertEquals(500, OpenFoodFacts.parseSearch(json).single().caloriesPer100g)
    }

    @Test
    fun scarta_valori_impossibili() {
        val kcalAlte = """{"hits":[{"code":"1","product_name":"A","nutriments":{"energy-kcal_100g":5000,"proteins_100g":1,"carbohydrates_100g":1,"fat_100g":1}}]}"""
        val macroOltre100 = """{"hits":[{"code":"2","product_name":"B","nutriments":{"energy-kcal_100g":300,"proteins_100g":60,"carbohydrates_100g":60,"fat_100g":30}}]}"""
        val negativi = """{"hits":[{"code":"3","product_name":"C","nutriments":{"energy-kcal_100g":300,"proteins_100g":-5,"carbohydrates_100g":10,"fat_100g":1}}]}"""
        assertTrue(OpenFoodFacts.parseSearch(kcalAlte).isEmpty())
        assertTrue(OpenFoodFacts.parseSearch(macroOltre100).isEmpty())
        assertTrue(OpenFoodFacts.parseSearch(negativi).isEmpty())
    }

    @Test
    fun scarta_prodotti_senza_nome_o_senza_codice() {
        val json = """{"hits":[
            {"code":"1","product_name":"  ","nutriments":{"energy-kcal_100g":100,"proteins_100g":1,"carbohydrates_100g":1,"fat_100g":1}},
            {"product_name":"Senza codice","nutriments":{"energy-kcal_100g":100,"proteins_100g":1,"carbohydrates_100g":1,"fat_100g":1}}
        ]}"""
        assertTrue(OpenFoodFacts.parseSearch(json).isEmpty())
    }

    @Test
    fun risposta_vuota_o_senza_hits_non_da_errori() {
        assertTrue(OpenFoodFacts.parseSearch("""{"hits":[]}""").isEmpty())
        assertTrue(OpenFoodFacts.parseSearch("""{"page":1}""").isEmpty())
    }

    @Test
    fun marca_come_testo_separato_da_virgole() {
        val json = """{"hits":[{"code":"9","brands":"Barilla, Altro","product_name":"Penne","nutriments":{"energy-kcal_100g":350,"proteins_100g":12,"carbohydrates_100g":72,"fat_100g":1.5}}]}"""
        assertEquals("Barilla", OpenFoodFacts.parseSearch(json).single().brand)
    }

    @Test
    fun almeno_un_macro_deve_esserci() {
        val json = """{"hits":[{"code":"1","product_name":"Solo kcal","nutriments":{"energy-kcal_100g":100}}]}"""
        assertTrue(OpenFoodFacts.parseSearch(json).isEmpty())
        assertNull(JSONObject(json).optJSONArray("hits")?.optJSONObject(0)?.optJSONObject("nutriments")?.optJSONObject("x"))
    }

    @Test
    fun `fibre zuccheri e sale, il sale anche dal sodio`() {
        val json = """{"hits":[{"code":"5","product_name":"Crackers","nutriments":{"energy-kcal_100g":420,"proteins_100g":10,"carbohydrates_100g":70,"fat_100g":10,"fiber_100g":4.5,"sugars_100g":3,"sodium_100g":0.8}}]}"""
        val food = OpenFoodFacts.parseSearch(json).single()
        assertEquals(4.5f, food.fiberPer100g!!, 0.001f)
        assertEquals(3f, food.sugarsPer100g!!, 0.001f)
        assertEquals(2f, food.saltPer100g!!, 0.001f)
        // in 50 g la metà
        val portion = food.portion(50)
        assertEquals(2.25f, portion.fiber!!, 0.001f)
        assertEquals(1f, portion.salt!!, 0.001f)
        // e cambiando la quantità si ricalcolano
        assertEquals(4.5f, portion.withGrams(100).fiber!!, 0.001f)
    }

    @Test
    fun `senza fibre il dato resta vuoto`() {
        val json = """{"hits":[{"code":"6","product_name":"Pane","nutriments":{"energy-kcal_100g":250,"proteins_100g":8,"carbohydrates_100g":50,"fat_100g":2}}]}"""
        val food = OpenFoodFacts.parseSearch(json).single()
        assertNull(food.fiberPer100g)
        assertNull(food.portion(100).fiber)
    }

    @Test
    fun `la ricerca chiede solo prodotti con le kcal, nella lingua dell'app e in inglese`() {
        val url = java.net.URLDecoder.decode(OpenFoodFacts.searchUrl("coca cola", "it"), "UTF-8")
        assertTrue(url, url.contains("q=coca cola nutriments.energy-kcal_100g:>0"))
        assertTrue(url, url.contains("langs=it,en"))
        assertTrue(OpenFoodFacts.searchUrl("x", "en").endsWith("langs=en"))
    }

    @Test
    fun `la ricerca toglie i caratteri speciali e cerca le parole accentate anche senza accenti`() {
        assertEquals("M M's", OpenFoodFacts.luceneQuery("M&M's"))
        assertEquals("yogurt 0", OpenFoodFacts.luceneQuery("yogurt 0%"))
        assertEquals("(müller OR muller) yogurt", OpenFoodFacts.luceneQuery("müller  yogurt"))
        assertEquals("nutella and biscotti", OpenFoodFacts.luceneQuery("nutella AND biscotti"))
        assertEquals("", OpenFoodFacts.luceneQuery(" :: "))
    }

    @Test
    fun `legge anche la risposta della ricerca classica`() {
        val json = """{"count":1,"products":[{"code":"5449000000996","brands":"Coca-Cola","product_name":"Coca-Cola Original Taste","nutriments":{"energy-kcal_100g":42,"proteins_100g":0,"carbohydrates_100g":10.6,"fat_100g":0}}]}"""
        val f = OpenFoodFacts.parseSearch(json).single()
        assertEquals("Coca-Cola", f.brand)
        assertEquals(42, f.caloriesPer100g)
    }

    @Test
    fun `le marche in forma di etichetta diventano leggibili`() {
        assertEquals("Mulino Bianco", OpenFoodFacts.brandFromTag("xx:mulino-bianco"))
        assertEquals("Barilla", OpenFoodFacts.brandFromTag("xx:Barilla"))
        assertEquals("Ferrero", OpenFoodFacts.brandFromTag("ferrero"))
        assertEquals("Mulino Bianco pan di stelle", OpenFoodFacts.brandFromTag("xx:Mulino Bianco pan di stelle"))
        assertNull(OpenFoodFacts.brandFromTag("xx:"))
    }

    @Test
    fun `il paese viene dalla regione del telefono, altrimenti dalla lingua`() {
        assertEquals("en:italy", OpenFoodFacts.countryTag("IT", "en"))
        assertEquals("en:brazil", OpenFoodFacts.countryTag("br", "pt"))
        assertEquals("en:spain", OpenFoodFacts.countryTag(null, "es"))
        assertEquals("en:italy", OpenFoodFacts.countryTag("", "it"))
        assertEquals("en:germany", OpenFoodFacts.countryTag("ZZ", "de"))
        // L'inglese senza regione nota non dice il paese
        assertNull(OpenFoodFacts.countryTag(null, "en"))
    }

    @Test
    fun `primo passo, i codici dei prodotti del paese senza filtro sulle kcal`() {
        val url = java.net.URLDecoder.decode(OpenFoodFacts.countrySearchUrl("müller", "it", "en:italy", 30), "UTF-8")
        assertTrue(url, url.contains("q=(müller OR muller) countries:\"en:italy\""))
        assertTrue(url, url.contains("fields=code&"))
        assertTrue(url, !url.contains("energy-kcal"))
        assertTrue(url, url.contains("page_size=30"))
    }

    @Test
    fun `secondo passo, i prodotti per codice tornano nell'ordine della ricerca`() {
        val codes = OpenFoodFacts.parseCodes(
            """{"hits":[{"code":"8001120005427"},{"code":"8002670004205"},{"code":""},{"code":"abc"},{"code":"8001120005427"}]}"""
        )
        assertEquals(listOf("8001120005427", "8002670004205"), codes)
        val url = java.net.URLDecoder.decode(OpenFoodFacts.byCodesUrl(codes), "UTF-8")
        assertTrue(url, url.contains("code=8001120005427,8002670004205&page_size=2"))
        // L'API li restituisce nel suo ordine: si rimettono in quello della ricerca
        val json = """{"count":2,"products":[
            {"code":"8002670004205","brands":"Galbani","product_name":"La senza lattosio","nutriments":{"energy-kcal_100g":215,"proteins_100g":17,"carbohydrates_100g":1,"fat_100g":16}},
            {"code":"8001120005427","brands":"Granarolo","product_name":"Mozzarella","nutriments":{"energy-kcal_100g":216,"proteins_100g":17,"carbohydrates_100g":1,"fat_100g":16}}
        ]}"""
        val foods = OpenFoodFacts.parseByCodes(json, codes)
        assertEquals(listOf("8001120005427", "8002670004205"), foods.map { it.barcode })
        assertEquals("Mozzarella (Granarolo)", foods[0].name)
    }

    @Test
    fun `la cache ricorda le ricerche per qualche minuto e al massimo un certo numero`() {
        var now = 0L
        val cache = OpenFoodFacts.SearchCache(max = 2, ttlMs = 1000, now = { now })
        val foods = OpenFoodFacts.parseSearch(sample)
        cache.put("a", foods)
        assertEquals(foods, cache.get("a"))
        now = 1001
        assertNull(cache.get("a"))
        cache.put("a", foods); cache.put("b", foods); cache.put("c", foods)
        assertNull(cache.get("a"))
        assertEquals(foods, cache.get("c"))
    }

    @Test
    fun `al massimo 8 ricerche dei prodotti al minuto`() {
        var now = 0L
        val quota = OpenFoodFacts.RateLimit(max = 8, windowMs = 60_000, now = { now })
        repeat(8) { assertTrue(quota.tryAcquire()) }
        assertTrue(!quota.tryAcquire())
        now = 59_999
        assertTrue(!quota.tryAcquire())
        now = 60_000
        assertTrue(quota.tryAcquire())
    }
}
