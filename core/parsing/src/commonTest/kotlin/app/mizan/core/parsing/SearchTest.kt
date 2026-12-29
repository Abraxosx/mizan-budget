package app.mizan.core.parsing

import app.mizan.core.math.CalendarDate
import app.mizan.core.math.Period
import kotlin.test.*

class SearchTest {
    private val today = CalendarDate.of(2026, 12, 29)
    private fun q(s: String) = SearchQuery.read(s, 0, today)

    @Test fun plainQuestionsAreUnderstood() {
        q("coffee last week").let { assertEquals(listOf("coffee"), it.words); assertTrue(CalendarDate.of(2026, 12, 23) in it.period!!); assertFalse(today in it.period!!) }
        assertEquals(50_000L, q("over 50k").min); assertEquals(50_000L, q("اكثر من ٥٠ الف").min); assertEquals(10_000L, q("taxi under 10,000").max.also { assertEquals(listOf("taxi"), q("taxi under 10,000").words) })
        assertEquals(Period(today.plusDays(-1), today.plusDays(-1)), q("قهوة أمس").period)
        assertEquals(11, q("rent november").period!!.start.month); assertEquals(2026, q("rent november").period!!.start.year)
        assertEquals(listOf("noori", "food"), q("Noori Food").words); assertTrue(q("Noori Food").plain); assertEquals(listOf("may"), q("may").words)
        assertEquals(SearchQuery(), q("  "))
    }
    @Test fun slipsAreForgiven() {
        for ((a, b) in listOf("cofee" to "Coffee", "coffe" to "Coffee shop", "cofef" to "Coffee", "carrefuor" to "Carrefour", "قهوه" to "قهوة", "فاتوره" to "الفاتورة", "resturant" to "Restaurant")) assertTrue(Search.matches(listOf(a), b), "$a ~ $b")
        for ((a, b) in listOf("tea" to "ten", "rent" to "Bread", "milk" to "Mall", "taxi" to "Talk show")) assertFalse(Search.matches(listOf(a), b), "$a !~ $b")
    }
    @Test fun bankNamesBecomeShopNames() {
        assertEquals("Noori Food", ShopNames.clean("POS*NOORI FD 04/26 SLY")); assertEquals("Carrefour", ShopNames.clean("PURCHASE CARREFOUR 0021 SUL"))
        assertEquals("Noori Foods", ShopNames.clean("POS*NOORI FD 04/26 SLY", listOf("Nali", "Noori Foods")))
        for (x in listOf("Noori Food", "H&M", "KFC", "مطعم الشام", "Uncle Hama 2", "BMW", "")) assertEquals(x, ShopNames.clean(x))
        assertEquals("12345", ShopNames.clean("12345"))
    }
    @Test fun misreadWordsArePutRight() {
        val w = mapOf("Carrefoor" to "Carrefour", "دجج" to "دجاج", "Carrefoor Majdi" to "Carrefour Majidi Mall")
        assertEquals("Carrefour 12", OcrWords.fix("CARREFOOR 12", w)); assertEquals("دجاج 6,500", OcrWords.fix("دجج 6,500", w)); assertEquals("Carrefour Majidi Mall", OcrWords.fix("Carrefoor Majdi", w))
        assertEquals("Carrefoors", OcrWords.fix("Carrefoors", w)); assertEquals("x", OcrWords.fix("x", emptyMap()))
    }
}
