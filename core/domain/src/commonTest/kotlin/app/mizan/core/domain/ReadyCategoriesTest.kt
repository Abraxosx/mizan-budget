package app.mizan.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReadyCategoriesTest {
    /** Carries out a plan the way the ledger does. */
    private fun List<Category>.after(p: ReadyPlan): List<Category> {
        val l = map { c -> when { c.id in p.show -> c.copy(archived = false); c.id in p.hide || c.parentId in p.hide -> c.copy(archived = true); else -> c } }.toMutableList()
        var id = l.maxOfOrNull { it.id } ?: 0
        for (c in p.add) {
            val top = l.firstOrNull { it.parentId == null && it.kind == c.kind && it.name == c.name }?.id ?: (++id).also { l += Category(id = it, name = c.name, kind = c.kind) }
            c.children.forEach { x -> l += Category(id = ++id, parentId = top, name = x.name, kind = c.kind) }
        }
        return l
    }
    private fun seen(l: List<Category>) = l.count { it.parentId == null && !it.archived }

    @Test fun everyReadyCategoryIsThereByDefault() {
        assertEquals(30, ReadyCategories.count)
        assertTrue(ReadyCategories.parts >= 200, "${ReadyCategories.parts}")
        for (t in listOf(StarterTemplate.FIFTY_THIRTY_TWENTY, StarterTemplate.ZERO_BASED, StarterTemplate.FREELANCER)) {
            assertEquals(Starter.library, Starter.setup(t).categories, t.name)
        }
        val fresh = emptyList<Category>().after(ReadyCategories.all(emptyList()))
        assertEquals(30, seen(fresh)); assertEquals(emptyList(), ReadyCategories.left(fresh))
        assertTrue(ReadyCategories.all(fresh).empty)
    }

    /** Somebody who got only a few at the start: everything comes, what was there keeps its number and its entries. */
    @Test fun aSmallStartIsFilledUp() {
        val few = listOf(Category(id = 1, name = "Groceries", kind = CategoryKind.EXPENSE), Category(id = 2, name = "Transport", kind = CategoryKind.EXPENSE, archived = true), Category(id = 3, name = "Beekeeping", kind = CategoryKind.EXPENSE))
        val p = ReadyCategories.all(few)
        assertEquals(setOf(2L), p.show); assertEquals(emptySet(), p.hide)
        val now = few.after(p)
        assertEquals(31, seen(now)); assertEquals(1, now.single { it.name == "Groceries" }.id)
        assertEquals(emptyList(), ReadyCategories.left(now))
    }

    /** A category that was hidden as a whole comes back with the parts a person made inside it. */
    @Test fun ownPartsComeBackWithTheirCategory() {
        val l = listOf(Category(id = 1, name = "Pets", kind = CategoryKind.EXPENSE, archived = true), Category(id = 2, parentId = 1, name = "Parrot seeds", kind = CategoryKind.EXPENSE, archived = true))
        assertEquals(setOf(1L, 2L), ReadyCategories.all(l).show)
    }

    @Test fun whatIsUntickedIsHiddenAndComesBack() {
        val all = emptyList<Category>().after(ReadyCategories.all(emptyList()))
        val choice = listOf("Pets", "Vehicle/Fuel")
        val p = ReadyCategories.plan(all, choice)
        assertTrue(p.add.isEmpty() && p.show.isEmpty()); assertEquals(2, p.hide.size)
        val now = all.after(p)
        // The page opens again with exactly what was saved.
        assertEquals(choice.toSet(), ReadyCategories.left(now).toSet())
        assertEquals(all.size, now.size)
        assertTrue(ReadyCategories.plan(now, ReadyCategories.left(now)).empty)
        val back = now.after(ReadyCategories.all(now))
        assertEquals(emptyList(), ReadyCategories.left(back)); assertEquals(all.map { it.id }, back.map { it.id })
    }
}
