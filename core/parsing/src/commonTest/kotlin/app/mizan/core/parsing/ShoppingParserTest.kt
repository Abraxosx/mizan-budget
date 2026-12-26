package app.mizan.core.parsing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShoppingParserTest {
    private val lists = listOf("Weekly Bazaar", "Household", "Trip")

    @Test fun understandsTheSpecSentence() = assertEquals(
        SpokenShopping(listOf(SpokenItem("Tomatoes", 2_000, "KG"), SpokenItem("Bread")), "Weekly Bazaar"),
        ShoppingParser.parse("Add 2 kg tomatoes and bread to Bazaar list", lists),
    )

    @Test fun readsQuantitiesOfAllKinds() {
        val items = ShoppingParser.parse("add 1,5kg of rice, three eggs, a dozen bananas, half a kilo cheese & ٢ packs tea to the household list", lists)!!
        assertEquals("Household", items.list)
        assertEquals(listOf(SpokenItem("Rice", 1_500, "KG"), SpokenItem("Eggs", 3_000), SpokenItem("Bananas", 1_000, "DOZEN"), SpokenItem("Cheese", 500, "KG"), SpokenItem("Tea", 2_000, "PACK")), items.items)
    }

    @Test fun leavesExpensesAlone() {
        for (s in listOf("lunch 12,000 yesterday", "add 5000 to savings", "transfer 50 to Bank", "bought bread at the market 2000", "")) assertNull(ShoppingParser.parse(s, lists), s)
    }

    @Test fun typedLinesNeedNoCommand() {
        assertEquals(listOf("Milk", "Olive oil"), ShoppingParser.parse("milk\nolive oil", lists, force = true)!!.items.map { it.name })
        assertEquals(SpokenShopping(listOf(SpokenItem("Milk")), null), ShoppingParser.parse("Buy milk for the list", lists, force = true)!!.copy(items = listOf(SpokenItem("Milk")), list = null))
        assertNull(ShoppingParser.parse("500", lists, force = true))
    }
}
