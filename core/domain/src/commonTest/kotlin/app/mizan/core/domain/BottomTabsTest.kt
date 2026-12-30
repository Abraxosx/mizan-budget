package app.mizan.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class BottomTabsTest {
    private val known = setOf("home", "transactions", "budgets", "tools", "insights", "reports", "scan", "copilot", "vault", "cards", "goals", "savings", "accounts")
    private fun ok(l: List<String>) = l.also { assertEquals(4, it.size); assertEquals(4, it.toSet().size); assertEquals(2, BottomTabs.left(it).size); assertEquals(2, BottomTabs.right(it).size) }

    @Test fun thereAreAlwaysFourDifferentPlaces() {
        for (saved in listOf("", "home", "home,home,home,home", "nothing,like,this,here", "budgets,home,x,insights", "tools,tools", "a,b,c,d,e,f", "reports,insights,vault,cards,scan", ",,,", "x,tools,budgets,home"))
            ok(BottomTabs.read(saved, known))
        assertEquals(BottomTabs.DEFAULT, BottomTabs.read("", known))
        assertEquals(listOf("reports", "insights", "vault", "cards"), BottomTabs.read("reports,insights,vault,cards,scan", known))
        assertEquals(listOf("budgets", "home", "transactions", "insights"), BottomTabs.read("budgets,home,x,insights", known).also(::ok))
    }

    @Test fun anyToolFitsInAnyPlace() {
        for (route in known) for (slot in 0..3) { val l = ok(BottomTabs.put(BottomTabs.DEFAULT, slot, route)); assertEquals(route, l[slot]); assertEquals(l, BottomTabs.read(BottomTabs.write(l), known)) }
        assertEquals(listOf("tools", "transactions", "insights", "home"), BottomTabs.put(BottomTabs.DEFAULT, 0, "tools"))
    }

    @Test fun roomIsMadeWithoutLosingHome() {
        assertEquals(listOf("home", "reports", "insights", "tools"), ok(BottomTabs.add(BottomTabs.DEFAULT, listOf("reports", "insights"))))
        assertEquals(listOf("home", "transactions", "reports", "tools"), ok(BottomTabs.add(BottomTabs.DEFAULT, listOf("reports"))))
        assertEquals(BottomTabs.DEFAULT, BottomTabs.add(BottomTabs.DEFAULT, listOf("insights")))
        assertEquals(listOf("reports", "insights", "vault", "cards"), ok(BottomTabs.add(BottomTabs.DEFAULT, listOf("reports", "insights", "vault", "cards"))))
        assertEquals(listOf("home", "reports", "transactions", "tools"), ok(BottomTabs.remove(listOf("home", "reports", "insights", "tools"), listOf("insights"))))
        assertEquals("", BottomTabs.write(BottomTabs.DEFAULT))
    }
}
