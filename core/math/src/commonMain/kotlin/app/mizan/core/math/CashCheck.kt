package app.mizan.core.math

/**
 * One wallet, counted by hand. [expected] is the balance of the cash account to the last unit, [counted] is what is really there,
 * both in minor units of the currency of that account. Nothing is converted and no other account comes in.
 */
data class CashCheck(val expected: Long, val counted: Long, val currency: String) {
    /** More than zero: there is more than expected. Less than zero: some is missing. */
    val difference: Long get() = MoneyMath.sub(counted, expected)
    val matches: Boolean get() = difference == 0L
    val amount: Long get() = MoneyMath.abs(difference)

    /** A wallet cannot hold less than nothing. The starting amount or some income was never written down. */
    val impossible: Boolean get() = expected < 0

    /** What the person most likely meant when 5 was typed for 5,000. */
    val meant: Long? get() = SmallNotes.thousands(counted, currency)?.takeIf { expected <= 0 || MoneyMath.abs(it - expected) < amount }

    /** The balance after the correction is written down. */
    val after: Long get() = LedgerMath.balance(expected, listOf(difference))
}
