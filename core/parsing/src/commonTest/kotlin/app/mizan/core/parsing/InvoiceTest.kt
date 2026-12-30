package app.mizan.core.parsing

import app.mizan.core.math.CalendarDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InvoiceTest {
    private val today = CalendarDate.parse("2026-12-30")
    private fun read(text: String, currency: String = "IQD") = InvoiceParser.parse(text.trimIndent().lines(), currency, today, listOf("Netflix", "Spotify", "YouTube Premium"))

    @Test fun anInvoiceFillsTheForm() {
        val x = read("""
            NETFLIX
            Invoice date: 28 Dec 2026
            Standard plan, monthly
            Service period 28/12/2026 - 28/01/2027
            Total 13,000 IQD
        """)
        assertEquals("Netflix", x.service); assertEquals(13_000L, x.amount); assertEquals("IQD", x.currency)
        assertEquals("2026-12-28", x.paid.toString()); assertEquals("2027-01-28", x.until.toString()); assertEquals(false, x.yearly); assertEquals(false, x.renews)
    }

    @Test fun aForeignYearlyReceipt() {
        val x = read("""
            Spotify AB
            Date paid
            December 5, 2026
            Premium Individual (yearly)
            Next billing date: December 5, 2027
            Amount due $99.90
        """)
        assertEquals("Spotify", x.service); assertEquals("USD", x.currency); assertEquals(9_990L, x.amount); assertEquals("2026-12-05", x.paid.toString()); assertEquals("2027-12-05", x.until.toString()); assertEquals(true, x.yearly); assertEquals(true, x.renews)
    }

    @Test fun arabicAndNothingInvented() {
        val x = read("""
            شركة الانترنت
            التاريخ ٢٥/١٢/٢٠٢٦
            صالح لغاية ٢٥/٠١/٢٠٢٧
            المجموع ٤٥٬٠٠٠ د.ع
        """)
        assertEquals(45_000L, x.amount); assertEquals("2026-12-25", x.paid.toString()); assertEquals("2027-01-25", x.until.toString())
        val y = read("Hello there"); assertNull(y.amount); assertNull(y.until); assertNull(y.paid)
    }
}
