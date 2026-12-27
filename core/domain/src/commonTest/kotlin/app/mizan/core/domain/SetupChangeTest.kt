package app.mizan.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SetupChangeTest {
    /** The categories as the app stores them after a start with [t]. */
    private fun household(t: StarterTemplate): List<Category> {
        var id = 0L
        return Starter.setup(t).let { s -> s.categories.filter { it.name !in s.optional } }.flatMap { c ->
            val top = ++id
            listOf(Category(id = top, name = c.name, kind = c.kind)) + c.children.map { Category(id = ++id, parentId = top, name = it.name, kind = c.kind) }
        }
    }

    @Test fun theSameSetupChangesNothing() = StarterTemplate.entries.forEach { t ->
        val e = SetupChange.plan(t, household(t), emptySet(), true, true)
        assertEquals(SetupEffect(0, emptyList(), emptyList(), false), e, t.name)
    }

    @Test fun usedPinnedAndOwnCategoriesStay() {
        val all = household(StarterTemplate.ZERO_BASED).toMutableList()
        val e = SetupChange.plan(StarterTemplate.MINIMAL, all, emptySet(), true, true)
        assertTrue(e.hidden.isNotEmpty())
        val tops = all.filter { it.parentId == null && it.id in e.hidden }
        val (used, pinned, extended) = tops
        val i = all.indexOf(pinned); all[i] = pinned.copy(pinned = true)
        all += Category(id = 9_001, parentId = extended.id, name = "Something of mine", kind = extended.kind)
        all += Category(id = 9_002, name = "Beekeeping", kind = CategoryKind.EXPENSE)
        val part = all.first { c -> c.parentId != null && all.any { it.id == c.parentId && it.id in e.hidden && it !in listOf(used, extended) && it.id != pinned.id } }
        val now = SetupChange.plan(StarterTemplate.MINIMAL, all, setOf(used.id, part.id), true, true)
        for (x in listOf(used.id, pinned.id, extended.id, part.id, part.parentId!!, 9_001, 9_002)) assertFalse(x in now.hidden, "$x")
        assertEquals(emptyList(), SetupChange.plan(StarterTemplate.MINIMAL, all, emptySet(), false, true).hidden)
    }

    @Test fun hiddenCategoriesComeBack() {
        val all = household(StarterTemplate.FREELANCER).map { it.copy(archived = true) }
        val e = SetupChange.plan(StarterTemplate.FREELANCER, all, emptySet(), true, false)
        assertEquals(all.filter { it.parentId == null }.map { it.id }.toSet(), e.back.toSet())
        assertTrue(e.dollars)
        assertEquals(0, e.added)
    }
}
