package com.yeonsik.fitness.shared.feature.routine.ui

import com.yeonsik.fitness.shared.feature.exercise.model.BodyPart
import com.yeonsik.fitnessapp.exercise.UiEquipmentCategory

data class CatalogFilters(
    val query: String = "",
    val bodyPart: BodyPart? = null,
    val primaryPart: String? = null,
    val equipment: UiEquipmentCategory? = null
) {
    val activeCount: Int get() = listOfNotNull(bodyPart, primaryPart, equipment).size

    fun matches(item: CatalogChoice): Boolean {
        if (bodyPart != null && item.bodyPartId != bodyPart.id) return false
        if (primaryPart != null && item.primaryPartId != primaryPart) return false
        if (equipment != null && UiEquipmentCategory.fromEquipmentVariant(item.equipmentVariant) != equipment) return false
        return item.name.contains(query, ignoreCase = true) || item.englishName.contains(query, ignoreCase = true)
    }
}

fun catalogPrimaryOptions(catalog: List<CatalogChoice>): List<Pair<String, String>> =
    catalog.asSequence()
        .filter { it.primaryPartId.isNotBlank() }
        .distinctBy { it.primaryPartId }
        .map { it.primaryPartId to it.primaryPartLabel.ifBlank { it.primaryPartId } }
        .sortedBy { it.second }
        .toList()
