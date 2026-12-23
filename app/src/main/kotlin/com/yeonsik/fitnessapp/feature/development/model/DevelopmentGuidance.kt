package com.yeonsik.fitnessapp.feature.development.model

import java.time.LocalDate

data class DevelopmentGuidance(
    val referenceDate: LocalDate,
    val training: List<DevelopmentSetSuggestion> = emptyList(),
    val nutrition: List<DevelopmentAdvice> = emptyList(),
    val recovery: DevelopmentAdvice? = null,
    val nutritionError: String? = null,
    val recoveryError: String? = null
)

enum class DevelopmentAdviceAction { MEALS, RECOVERY, BODY }

data class DevelopmentAdvice(
    val id: String,
    val title: String,
    val summary: String,
    val evidence: List<String>,
    val action: DevelopmentAdviceAction,
    val actionLabel: String,
    val priority: Int = 0
)
