package app.mizan.core.math

/** Currencies in which nobody means "25" when typing 25: the smallest note is worth far more than one unit. */
object SmallNotes {
    /** Smallest amount one really pays with. Below it a typed figure almost always means thousands. */
    private val smallest = mapOf("IQD" to 250L, "LBP" to 1_000L, "IRR" to 1_000L, "SYP" to 100L, "IDR" to 500L, "VND" to 1_000L, "UZS" to 200L, "GNF" to 500L, "LAK" to 500L, "MMK" to 100L, "COP" to 100L, "PYG" to 100L, "KHR" to 100L)
    /** Amounts under a thousand that exist as a note or as change, so they are left alone. */
    private val real = mapOf("IQD" to setOf(250L, 500L, 750L))

    /** 25 becomes 25 000 for the Iraqi dinar. Null when the figure can be meant as it is. [amount] is in minor units. */
    fun thousands(amount: Long, currency: String): Long? {
        val note = smallest[currency] ?: return null
        val c = Currencies.of(currency)
        var unit = 1L
        repeat(c.decimals) { unit *= 10 }
        if (amount <= 0 || amount % unit != 0L) return null
        val whole = amount / unit
        return if (whole >= 1_000 || whole in real[currency].orEmpty() || (note < 1_000 && currency != "IQD" && whole >= note)) null else MoneyMath.mulDiv(amount, 1_000, 1)
    }
}

/** What a generator subscription costs. [milliamps] keeps half amperes exact: 2.5 A is 2500. */
object GeneratorBill {
    fun total(milliamps: Long, pricePerAmp: Long): Long = MoneyMath.mulDiv(pricePerAmp, milliamps, 1_000)
}

/** "1.10.0" is newer than "1.9.3". Anything unreadable never counts as newer. */
object Versions {
    fun isNewer(offered: String, installed: String): Boolean {
        val a = parts(offered) ?: return false
        val b = parts(installed) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun parts(v: String): List<Int>? = v.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }
}
