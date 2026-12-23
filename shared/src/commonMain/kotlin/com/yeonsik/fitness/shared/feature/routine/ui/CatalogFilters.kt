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

    fun selectMuscle(id: String?, catalog: List<CatalogChoice>): CatalogFilters {
        if (id == null) return copy(bodyPart = null, primaryPart = null)
        val preset = catalog.firstOrNull { it.primaryPartId == id && id.isNotBlank() } ?: return this
        return copy(bodyPart = BodyPart.fromId(preset.bodyPartId), primaryPart = id)
    }

    fun matches(item: CatalogChoice): Boolean =
        accepts(item) && (query.isBlank() || (item.aliases + item.exactAliases + item.name + item.englishName)
            .any { it.contains(query.trim(), ignoreCase = true) })

    internal fun accepts(item: CatalogChoice): Boolean {
        if (bodyPart != null && item.bodyPartId != bodyPart.id) return false
        if (primaryPart != null && item.primaryPartId != primaryPart) return false
        if (equipment != null && UiEquipmentCategory.fromEquipmentVariant(item.equipmentVariant) != equipment) return false
        return true
    }
}

fun catalogPrimaryOptions(catalog: List<CatalogChoice>): List<Pair<String, String>> =
    catalog.asSequence()
        .filter { it.primaryPartId.isNotBlank() }
        .distinctBy { it.primaryPartId }
        .map { it.primaryPartId to it.primaryPartLabel.ifBlank { it.primaryPartId } }
        .sortedBy { it.second }
        .toList()
