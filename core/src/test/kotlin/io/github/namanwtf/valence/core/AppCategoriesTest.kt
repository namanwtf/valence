package io.github.namanwtf.valence.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppCategoriesTest {
    // a tiny stand-in for a drawer app: its name (to prove A–Z stays within a group) and its declared category
    private data class App(val name: String, val category: Int)

    private fun group(vararg apps: App) = AppCategories.group(apps.toList()) { it.category }

    @Test
    fun emptyInputGivesNoSections() {
        assertEquals(emptyList(), AppCategories.group(emptyList<App>()) { it.category })
    }

    @Test
    fun sectionsFollowTheFixedOrderNotInputOrder() {
        val sections = group(
            App("Clash", AppCategories.GAME),
            App("Docs", AppCategories.PRODUCTIVITY),
            App("Chat", AppCategories.SOCIAL),
        )
        // SOCIAL, then PRODUCTIVITY, then GAME — regardless of the order they arrived in
        assertEquals(listOf(AppCategories.SOCIAL, AppCategories.PRODUCTIVITY, AppCategories.GAME), sections.map { it.category })
    }

    @Test
    fun appsKeepTheirIncomingOrderWithinASection() {
        val sections = group(
            App("Ada", AppCategories.PRODUCTIVITY),
            App("Zeb", AppCategories.PRODUCTIVITY),
            App("Mia", AppCategories.PRODUCTIVITY),
        )
        assertEquals(1, sections.size)
        assertEquals(listOf("Ada", "Zeb", "Mia"), sections.single().items.map { it.name })
    }

    @Test
    fun emptyCategoriesAreLeftOut() {
        val sections = group(App("Chat", AppCategories.SOCIAL))
        assertEquals(1, sections.size)
        assertEquals(AppCategories.SOCIAL, sections.single().category)
    }

    @Test
    fun otherIsAlwaysLast() {
        val sections = group(
            App("Mystery", AppCategories.OTHER),
            App("Chat", AppCategories.SOCIAL),
        )
        assertEquals(AppCategories.OTHER, sections.last().category)
        assertEquals("Other", sections.last().label)
    }

    @Test
    fun unknownCategoriesFoldIntoOther() {
        // a category code from a newer Android than we know (and one undeclared) both land in "Other"
        val sections = group(
            App("Future", 99),
            App("None", AppCategories.OTHER),
        )
        assertEquals(1, sections.size)
        assertEquals(AppCategories.OTHER, sections.single().category)
        assertEquals(listOf("Future", "None"), sections.single().items.map { it.name })
    }

    @Test
    fun everyKnownCategoryHasADistinctLabel() {
        val labels = AppCategories.ORDER.map { AppCategories.label(it) }
        assertEquals(labels.size, labels.toSet().size)
        assertTrue(labels.all { it.isNotBlank() })
    }
}
