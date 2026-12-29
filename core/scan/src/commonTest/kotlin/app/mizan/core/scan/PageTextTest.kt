package app.mizan.core.scan

import kotlin.test.Test
import kotlin.test.assertEquals

class PageTextTest {
    private fun w(t: String, left: Int, top: Int, width: Int = 80, height: Int = 20) = Word(t, Box(left, top, left + width, top + height))

    @Test fun namesAndPricesOfOneRowAreJoined() =
        assertEquals(listOf("Corner Shop", "Milk   2,500", "Bread   1,000"), PageText.lines(listOf(w("1,000", 400, 104), w("Corner", 100, 10), w("Shop", 185, 11), w("Milk", 20, 60), w("2,500", 400, 63), w("Bread", 20, 100))))

    @Test fun arabicRowsReadFromTheRightWithTheAmountLast() =
        assertEquals(listOf("المجموع   ٦٤,٠٠٠"), PageText.lines(emptyList(), listOf(w("المجموع", 400, 50, 90, 30)), listOf(Word("٦٤,٠٠٠", Box(20, 56, 90, 74)))))

    @Test fun whatTheOtherReadersMistakeIsLeftOut() {
        val latin = listOf(w("jgarall", 402, 52, 86, 26), w("TE,...", 20, 55, 70, 20), w("Total", 200, 120), w("5,500", 400, 120))
        assertEquals(listOf("المجموع   ٦٤,٠٠٠", "Total   5,500"), PageText.lines(latin, listOf(w("المجموع", 400, 50, 90, 30), w("٦٤٫", 22, 56, 60, 18)), listOf(Word("٦٤,٠٠٠", Box(20, 56, 90, 74)))))
    }

    @Test fun aHeadingThatNobodyCouldReadIsNoName() {
        val names = listOf("حليب", "خبز", "دجاج", "شاي", "المجموع").mapIndexed { i, t -> w(t, 400, 60 + 40 * i) }
        assertEquals("حليب", PageText.lines(listOf(w("äilaluull", 150, 5), w("glgul", 260, 6)), names).first())
        assertEquals("Carrefour", PageText.lines(listOf(w("Carrefour", 150, 5)), names).first())
        assertEquals("corner shop", PageText.lines(listOf(w("corner", 150, 5), w("shop", 240, 5))).first())
    }

    @Test fun westernFiguresInAnArabicRowAreKept() =
        assertEquals(listOf("حليب   2,000"), PageText.lines(listOf(w("2,000", 20, 52)), listOf(w("حليب", 400, 50)), emptyList()))

    @Test fun aSlopingPageKeepsItsRows() {
        val words = (0 until 6).flatMap { r -> listOf(w("item$r", 20, 40 * r + 8), w("${r}00", 500, 40 * r)) }
        assertEquals((0 until 6).map { "item$it   ${it}00" }, PageText.lines(words))
    }

    @Test fun nothingReadGivesNoLines() = assertEquals(emptyList(), PageText.lines(listOf(w(" ", 1, 1))))
}
