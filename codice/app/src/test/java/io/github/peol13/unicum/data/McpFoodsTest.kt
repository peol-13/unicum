package io.github.peol13.unicum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class McpFoodsTest {
    @Test
    fun laQuantitaNelNomeSiToglie() {
        assertEquals("Mozzarelline impanate", McpFoods.cleanName("Mozzarelline impanate (13 pezzi)"))
        assertEquals("Biscotti", McpFoods.cleanName("Biscotti (circa 30 g)"))
        assertEquals("Latte (1,5%)", McpFoods.cleanName("Latte (1,5%)"))
        assertEquals("Pane (integrale)", McpFoods.cleanName("Pane (integrale)"))
    }

    @Test
    fun ilNomeSiRiconosceSenzaMaiuscoleEAccentiEVinceIlPrimo() {
        val mine = Food("Mozzarella", 260)
        val base = Food("mozzarella", 253)
        assertEquals(mine, McpFoods.match("MOZZARELLA (125 g)", listOf(mine, base)))
        assertNull(McpFoods.match("Mozzarelline", listOf(mine, base)))
    }
}
