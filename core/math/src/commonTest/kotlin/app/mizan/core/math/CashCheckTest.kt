package app.mizan.core.math

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CashCheckTest {
    @Test fun moreThanExpected() = CashCheck(16_000, 20_000, "IQD").run {
        assertEquals(4_000, difference); assertEquals(4_000, amount); assertFalse(matches); assertFalse(impossible)
    }

    @Test fun lessThanExpected() = CashCheck(16_000, 9_500, "IQD").run {
        assertEquals(-6_500, difference); assertEquals(6_500, amount); assertFalse(matches)
    }

    @Test fun nothingAtAllIsACountAsWell() = CashCheck(16_000, 0, "IQD").run { assertEquals(-16_000, difference); assertNull(meant) }

    @Test fun itMatches() = CashCheck(16_000, 16_000, "IQD").run {
        assertEquals(0, difference); assertTrue(matches); assertNull(LedgerMath.reconciliationEntry(expected, counted))
    }

    /** Every wallet is counted in its own currency, in its own smallest unit, and none of them touches another. */
    @Test fun eachCurrencyByItself() {
        val wallets = listOf(CashCheck(250_000, 245_000, "IQD"), CashCheck(120_50, 121_00, "USD"), CashCheck(75_250, 75_250, "KWD"))
        assertEquals(listOf(-5_000L, 50L, 0L), wallets.map { it.difference })
        wallets.forEach { assertEquals(it.counted, it.after) }
    }

    /** What was reported: nothing at the start, 1,000 spent, 5,000 counted. The arithmetic is right, but the cause has to be named. */
    @Test fun aWalletBelowNothingSaysWhy() = CashCheck(-1_000, 5_000, "IQD").run {
        assertEquals(6_000, difference); assertTrue(impossible); assertEquals(5_000, after)
    }

    @Test fun theCorrectionBringsTheBalanceToWhatWasCounted() {
        for ((a, b) in listOf(16_000L to 20_000L, 16_000L to 9_500L, -1_000L to 5_000L, 0L to 0L, Long.MAX_VALUE / 4 to 1L)) {
            val entry = LedgerMath.reconciliationEntry(a, b) ?: 0
            assertEquals(CashCheck(a, b, "IQD").difference, entry)
            assertEquals(b, LedgerMath.balance(a, listOf(entry)))
        }
    }

    @Test fun shortFiguresAreAskedAbout() {
        assertEquals(16_000, CashCheck(16_000, 16, "IQD").meant)
        assertNull(CashCheck(16_000, 16_000, "IQD").meant)
        assertNull(CashCheck(100_00, 16_00, "USD").meant)
    }
}
