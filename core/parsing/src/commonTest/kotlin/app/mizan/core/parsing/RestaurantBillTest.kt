package app.mizan.core.parsing

import app.mizan.core.math.CalendarDate
import kotlin.test.Test
import kotlin.test.assertEquals

class RestaurantBillTest {
    private val today = CalendarDate.parse("2026-12-29")
    private fun read(currency: String, vararg l: String) = ReceiptParser.parse(l.toList(), currency, today)

    @Test fun aLargeDinner() {
        val r = read("IQD", "Noori Restaurant", "Table 12   28/12/2026", "2 x Mixed Grill 60,000", "Mezze x3 45,000", "4 Kebab 48,000", "Water 12 500 6,000", "Red Wine 65,000 2 130,000", "Cake 7,000", "Subtotal 296,000", "Service 10% 29,600", "VAT 5% 14,800", "Tip 20,000", "Discount 35,400", "Total 325,000")
        assertEquals(listOf("Mixed Grill" to 2, "Mezze" to 3, "Kebab" to 4, "Water" to 12, "Red Wine" to 2, "Cake" to 1), r.lines.map { it.name to it.quantity })
        assertEquals(296_000, r.subtotal); assertEquals(listOf(29_600L, 14_800L, 20_000L, 35_400L, 0L), listOf(r.service, r.tax, r.tip, r.discount, r.fees)); assertEquals(325_000, r.total); assertEquals(0, r.missing); assertEquals("Noori Restaurant", r.merchant)
    }

    @Test fun arabicWithEasternDigits() {
        val r = read("IQD", "مطعم السليمانية", "كباب ×٢ ٢٤,٠٠٠", "سلطة ٥,٠٠٠", "المجموع الفرعي ٢٩,٠٠٠", "الخدمة ١٠٪ ٢,٩٠٠", "الضريبة ١,٤٥٠", "التوصيل ٣,٠٠٠", "خصم ١,٣٥٠", "الاجمالي ٣٥,٠٠٠")
        assertEquals(listOf(2, 1), r.lines.map { it.quantity }); assertEquals(listOf(2_900L, 1_450L, 3_000L, 1_350L), listOf(r.service, r.tax, r.fees, r.discount)); assertEquals(0, r.missing)
    }

    @Test fun whatTheTotalSettles() {
        // The price of one is printed next to the number.
        val one = read("IQD", "Cafe", "2 x Latte 4,000", "Cake 5,000", "Total 13,000"); assertEquals(listOf(8_000L, 5_000L), one.lines.map { it.amount }); assertEquals(0, one.missing)
        // The tax is in the prices already.
        val inside = read("USD", "Diner", "Burger 12.00", "Fries 4.00", "VAT 2.09", "Total 16.00"); assertEquals(0, inside.tax); assertEquals(0, inside.missing)
        // Only a percentage, without the amount.
        val rate = read("IQD", "Cafe", "Tea 10,000", "Service 10%", "Total 11,000"); assertEquals(1_000, rate.service); assertEquals(0, rate.missing)
        // A line that was not read shows up as missing.
        assertEquals(6_000, read("IQD", "Cafe", "Tea 10,000", "Service 1,000", "Total 17,000").missing)
        // The tax number of the shop is no tax, and a total with tax is a total.
        val number = read("IQD", "Shop", "Tax No. 445566", "Milk 2,500", "Total incl. tax 2,500"); assertEquals(0, number.tax); assertEquals(2_500, number.total); assertEquals(0, number.missing)
    }
}
