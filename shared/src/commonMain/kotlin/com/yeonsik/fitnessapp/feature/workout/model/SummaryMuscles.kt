package com.yeonsik.fitnessapp.feature.workout.model

data class SummaryMuscle(val uiPart: String?, val primarySubPart: String?)

fun summaryMuscleLabels(completed: List<SummaryMuscle>): List<String> {
    val parts = completed.mapNotNull { row ->
        val uiPart = summaryProjectionPartKey(row.uiPart) ?: return@mapNotNull null
        if (uiPart == "arms") summaryProjectionPartKey(row.primarySubPart) else uiPart
    }.toSet()
    return FITNESS_SUMMARY_PROJECTION_PART_LABELS
        .filter { (part, _) -> part in parts }
        .map { (_, label) -> label }
}

private fun summaryProjectionPartKey(value: String?): String? = when (value?.trim()?.lowercase()) {
    "가슴", "chest" -> "chest"
    "등", "back" -> "back"
    "하체", "legs" -> "legs"
    "어깨", "shoulders" -> "shoulders"
    "복부", "복근", "abs" -> "abs"
    "삼두", "triceps" -> "triceps"
    "이두", "biceps" -> "biceps"
    "팔", "arms" -> "arms"
    else -> null
}

private val FITNESS_SUMMARY_PROJECTION_PART_LABELS = listOf(
    "chest" to "가슴",
    "back" to "등",
    "legs" to "하체",
    "shoulders" to "어깨",
    "abs" to "복근",
    "triceps" to "삼두",
    "biceps" to "이두"
)
