package app.mizan.core.math

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlansTest {
    @Test fun aMillionDinarsIsDividedAsPromised() {
        assertEquals(mapOf(Bucket.NEEDS to 500_000L, Bucket.WANTS to 300_000L, Bucket.SAVINGS to 200_000L), MoneyPlan.of(PlanKind.FIFTY).split(1_000_000))
        assertEquals(1_000_001L, MoneyPlan.of(PlanKind.FIFTY).split(1_000_001).values.sum())
    }
    @Test fun anotherSavingsShareKeepsTheRestInProportion() {
        val p = MoneyPlan.of(PlanKind.CUSTOM).saving(3_600); assertEquals(MoneyPlan(PlanKind.CUSTOM, 4_000, 2_400, 3_600), p)
        for (x in 0L..10_000L step 37) assertEquals(10_000L, MoneyPlan.of(PlanKind.CUSTOM).saving(x).shares.values.sum())
        assertEquals(10_000L, MoneyPlan.of(PlanKind.CUSTOM).saving(10_000).saving(1_000).shares.values.sum())
    }
    @Test fun damagedPlansAreNoPlans() {
        val p = MoneyPlan(PlanKind.CUSTOM, 4_000, 2_000, 4_000); assertEquals(p, MoneyPlan.read(p.write()))
        for (x in listOf("", "FIFTY", "FIFTY;1;2;3", "OTHER;5000;3000;2000", "CUSTOM;-1;5001;5000", "CUSTOM;a;b;c")) assertNull(MoneyPlan.read(x), x)
    }
}
