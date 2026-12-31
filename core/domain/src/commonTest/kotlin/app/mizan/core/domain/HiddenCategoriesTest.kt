package app.mizan.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class HiddenCategoriesTest {
    private fun c(id: Long, parent: Long? = null, hidden: Boolean = false) = Category(id = id, parentId = parent, name = "C$id", kind = CategoryKind.EXPENSE, archived = hidden, sortOrder = id.toInt())
    private val all = listOf(c(1, hidden = true), c(2, 1, true), c(3, 1), c(4), c(5, 4, true), c(6, 4), c(7))

    @Test fun whatIsHiddenLiesInItsCategory() {
        val l = HiddenCategories.groups(all, CategoryKind.EXPENSE)
        assertEquals(listOf(1L to listOf(2L, 3L), 4L to listOf(5L)), l.map { g -> g.parent.id to g.parts.map { it.id } }); assertEquals(listOf(true, false), l.map { it.whole })
        assertEquals(emptyList(), HiddenCategories.groups(all, CategoryKind.INCOME))
    }

    @Test fun theCategoryAlwaysComesWithItsParts() {
        val g = HiddenCategories.groups(all, CategoryKind.EXPENSE).first()
        assertEquals(mapOf(1L to true, 2L to true, 3L to true), HiddenCategories.restore(g))
        assertEquals(mapOf(1L to true, 2L to true, 3L to false), HiddenCategories.restore(g, setOf(2)))
        assertEquals(mapOf(1L to true, 2L to false, 3L to false), HiddenCategories.restore(g, emptySet()))
        assertEquals(mapOf(1L to false, 2L to false, 3L to true), HiddenCategories.before(g))
    }
}
