package com.yeonsik.fitness.shared.feature.routine

import com.yeonsik.fitness.shared.feature.exercise.model.BodyPart
import com.yeonsik.fitness.shared.feature.routine.ui.CatalogChoice
import com.yeonsik.fitness.shared.feature.routine.ui.CatalogFilters
import com.yeonsik.fitnessapp.feature.exercise.ui.groupForMuscleLayer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CatalogMuscleSelectionTest {
    @Test fun selectBothFiltersAndPreserveSearch() {
        val catalog = listOf(CatalogChoice("bench", "벤치", "벤치", "Bench", "chest", "upper_chest"))
        val initial = CatalogFilters(query = "벤치", bodyPart = BodyPart.BACK)
        val selected = initial.selectMuscle("upper_chest", catalog)
        assertEquals(CatalogFilters("벤치", BodyPart.CHEST, "upper_chest"), selected)
        assertEquals(selected, selected.selectMuscle("invalid", catalog))
        assertEquals(CatalogFilters("벤치"), selected.selectMuscle(null, catalog))
    }

    @Test fun specificityThenStableIdWithinAvailableGroups() {
        val groups = mapOf("all" to listOf("a", "b"), "second" to listOf("a"), "first" to listOf("a"))
        assertEquals("first", groupForMuscleLayer("a", groups, groups.keys))
        assertEquals("all", groupForMuscleLayer("a", groups, setOf("all")))
        assertNull(groupForMuscleLayer("a", groups, emptySet()))
    }
}
