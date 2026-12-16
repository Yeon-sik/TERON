package com.yeonsik.fitness.shared.feature.routine.ui

import com.yeonsik.fitnessapp.exercise.UiEquipmentCategory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CatalogIndexTest {
    private val plank = CatalogChoice(
        "base", "플랭크", "플랭크", "Plank", equipmentVariant = "bodyweight",
        familyId = "plank", familyName = "코어", familyEnglishName = "Core",
        aliases = listOf("기본 자세", "static"), exactAliases = listOf("hold")
    )
    private val side = plank.copy(
        id = "side", name = "사이드 플랭크", englishName = "Side Plank",
        equipmentVariant = "band", aliases = listOf("static", "hold"), exactAliases = emptyList()
    )
    private val index = CatalogIndex(listOf(plank, side, plank))

    @Test fun exactNameSelectsOneWhilePartialQueryOpensVariants() {
        assertEquals(listOf(plank), index.search(CatalogFilters(" PLANK ")).single().choices)
        assertEquals(listOf(plank, side), index.search(CatalogFilters("plan")).single().choices)
        assertEquals(listOf(side), index.search(CatalogFilters("side_pl-ank")).single().choices)
    }

    @Test fun groupFallbackOnlyIncludesEligibleVariants() {
        assertEquals(2, index.search(CatalogFilters("core")).single().choices.size)
        val filter = CatalogFilters("코어", equipment = UiEquipmentCategory.BAND)
        assertEquals(listOf(side), index.search(filter).single().choices)
        assertTrue(index.search(filter.copy(query = "plank")).isEmpty())
    }

    @Test fun ambiguousAliasKeepsBothUnlessAnExplicitTargetExists() {
        assertEquals(2, index.search(CatalogFilters("static")).single().choices.size)
        assertEquals(listOf(plank), index.search(CatalogFilters("hold")).single().choices)
        assertEquals(listOf(plank), index.search(CatalogFilters("기본   자세")).single().choices)
    }

    @Test fun recentOrderUsesTheWholeFamilyAndNameOrderCanOverrideIt() {
        val other = CatalogChoice("a", "A", "A", "A")
        val all = CatalogIndex(listOf(other, plank, side))
        val recent = mapOf("side" to "2026-12-05")
        val filter = CatalogFilters(equipment = UiEquipmentCategory.BODYWEIGHT)
        assertEquals("2026-12-05", all.search(filter, recent).single().lastPerformedAt)
        assertEquals("plank", all.search(CatalogFilters(), recent).first().id)
        assertEquals("a", all.search(CatalogFilters(), recent, sortByRecent = false).first().id)
    }

    @Test fun searchRelevancePrecedesRecencyAndTiesFallBackToName() {
        val first = CatalogChoice("a", "A", "A", "Side Raise")
        val second = CatalogChoice("b", "B", "B", "Raise High")
        val catalog = CatalogIndex(listOf(second, first))
        val recent = mapOf("a" to "2026-01-02", "b" to "2026-01-01")
        assertEquals("b", catalog.search(CatalogFilters("rais"), recent).first().id)
        assertEquals("a", catalog.search(CatalogFilters()).first().id)
        assertEquals("a", catalog.search(CatalogFilters(), recent + ("b" to "2026-01-02")).first().id)
        assertEquals("b", catalog.search(CatalogFilters(), recent + ("b" to "2026-01-03")).first().id)
    }

    @Test fun existingVariantsCannotBeQueuedOrReplaceAPendingChoice() {
        val added = setOf(plank.id)
        assertTrue(toggleCatalogChoice(emptyList(), plank, false, added).isEmpty())
        val pending = toggleCatalogChoice(emptyList(), side, false, added)
        assertEquals(listOf(side), pending)
        assertEquals(pending, toggleCatalogChoice(pending, plank, true, added))
    }

    @Test fun togglingPreservesOrderAndReplacementKeepsOnlyOneId() {
        val initial = toggleCatalogChoice(listOf(plank), side, singleSelection = false)
        assertEquals(listOf(plank, side), initial)
        val remaining = toggleCatalogChoice(initial, plank.copy(displayName = "다른 표시"), false)
        assertEquals(listOf(side), remaining)
        assertEquals(listOf(side, plank), toggleCatalogChoice(remaining, plank, false))
        assertEquals(listOf(plank), toggleCatalogChoice(remaining, plank, true))
    }
}
