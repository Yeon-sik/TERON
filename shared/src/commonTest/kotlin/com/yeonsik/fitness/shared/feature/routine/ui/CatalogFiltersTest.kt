package com.yeonsik.fitness.shared.feature.routine.ui

import com.yeonsik.fitness.shared.feature.exercise.model.BodyPart
import com.yeonsik.fitnessapp.exercise.UiEquipmentCategory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CatalogFiltersTest {
    private val press = CatalogChoice("press", "머신 디클라인 체스트 프레스", "프레스",
        "Machine Decline Chest Press", "chest", "lower_chest", "하부 가슴", "machine")

    @Test fun filtersCombineWithKoreanOrEnglishAndPreserveOrder() {
        val filters = CatalogFilters("decline", BodyPart.CHEST, "lower_chest", UiEquipmentCategory.MACHINE)
        assertEquals(3, filters.activeCount)
        assertTrue(filters.matches(press))
        assertTrue(filters.copy(query = "디클라인").matches(press))
        assertFalse(filters.copy(query = "bench").matches(press))
        assertFalse(filters.copy(bodyPart = BodyPart.BACK).matches(press))
        assertFalse(filters.copy(primaryPart = "upper_chest").matches(press))
        assertFalse(filters.copy(equipment = UiEquipmentCategory.CABLE).matches(press))
        val items = listOf(press, press.copy(id = "second", equipmentVariant = "smith_machine"))
        assertEquals(items, items.filter(filters::matches))
    }

    @Test fun unclassifiedEntriesRemainVisibleOnResetAndOptionsUseIds() {
        val missing = CatalogChoice("other", "기타", "기타", "")
        val catalog = listOf(missing, press, press.copy(id = "alias"))
        assertEquals(listOf("lower_chest" to "하부 가슴"), catalogPrimaryOptions(catalog))
        assertEquals(catalog, catalog.filter(CatalogFilters()::matches))
        assertFalse(CatalogFilters(primaryPart = "lower_chest").matches(missing))
        assertTrue(CatalogFilters(equipment = UiEquipmentCategory.OTHER).matches(missing))
    }

    @Test fun equipmentVariantsUseAndroidGroups() {
        val groups = mapOf(
            UiEquipmentCategory.FREE_WEIGHT to "barbell dumbbell kettlebell plate trap_bar",
            UiEquipmentCategory.BODYWEIGHT to "bodyweight gymnastic_rings",
            UiEquipmentCategory.MACHINE to "machine smith_machine",
            UiEquipmentCategory.BAND to "band",
            UiEquipmentCategory.CABLE to "cable",
            UiEquipmentCategory.OTHER to "other unknown"
        )
        groups.forEach { (category, ids) ->
            ids.split(" ").forEach { assertEquals(category, UiEquipmentCategory.fromEquipmentVariant(it)) }
        }
        assertEquals(UiEquipmentCategory.MACHINE, UiEquipmentCategory.fromEquipmentVariant(" MACHINE "))
        assertEquals(UiEquipmentCategory.OTHER, UiEquipmentCategory.fromEquipmentVariant(null))
    }
}
