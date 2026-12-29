package app.mizan.core.math

enum class PlanKind(val title: String, val rule: String, val meaning: String) {
    FIFTY("50/30/20", "50% needs · 30% wants · 20% savings", "Half pays for what you cannot do without, such as rent and food. Almost a third is for what you enjoy. The rest is for later."),
    PAY_FIRST("Pay yourself first", "Save first on payday, spend the rest", "On payday the savings leave before anything else. What is left is yours to spend, without counting every category."),
    ZERO("Give every dinar a job", "Every part of your income gets a purpose", "You divide the whole income over your categories and savings until nothing is left over. Best if you like to know exactly where money goes."),
    CUSTOM("My own mix", "Set your own targets", "You choose the three shares yourself, and change them whenever life changes."),
}

/** How somebody wants to divide an income. The shares are hundredths of a percent and always add up to all of it. */
data class MoneyPlan(val kind: PlanKind, val needs: Long = 5_000, val wants: Long = 3_000, val savings: Long = 2_000) {
    init { require(needs >= 0 && wants >= 0 && savings >= 0 && needs + wants + savings == MoneyMath.BPS) }

    val shares: Map<Bucket, Long> get() = mapOf(Bucket.NEEDS to needs, Bucket.WANTS to wants, Bucket.SAVINGS to savings)
    /** What each part means for this income. Not a single coin gets lost in rounding. */
    fun split(income: Long): Map<Bucket, Long> = FiftyThirtyTwenty.evaluate(income, emptyMap(), shares).associate { it.bucket to it.target }

    /** The same plan with another part for savings. Needs and wants share the rest as before. */
    fun saving(share: Long): MoneyPlan {
        val s = share.coerceIn(0, MoneyMath.BPS); val rest = MoneyMath.splitByWeights(MoneyMath.BPS - s, if (needs + wants == 0L) listOf(5L, 3L) else listOf(needs, wants))
        return copy(needs = rest[0], wants = rest[1], savings = s)
    }
    fun write(): String = "$kind;$needs;$wants;$savings"

    companion object {
        fun of(kind: PlanKind) = MoneyPlan(kind)
        /** Damaged or old values are no plan rather than a wrong one. */
        fun read(text: String): MoneyPlan? = runCatching { val p = text.split(';'); MoneyPlan(PlanKind.valueOf(p[0]), p[1].toLong(), p[2].toLong(), p[3].toLong()) }.getOrNull()
        /** What the choice of an older version stood for. */
        fun ofTemplate(template: String): MoneyPlan? = when (template) { "FIFTY_THIRTY_TWENTY" -> MoneyPlan(PlanKind.FIFTY); "ZERO_BASED" -> MoneyPlan(PlanKind.ZERO); else -> null }
    }
}
