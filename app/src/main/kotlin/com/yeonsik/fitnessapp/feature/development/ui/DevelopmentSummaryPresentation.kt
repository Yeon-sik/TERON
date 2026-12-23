package com.yeonsik.fitnessapp.feature.development.ui


import com.yeonsik.fitnessapp.feature.development.model.DevelopmentSetSuggestion

/** Presentation only: the advisor remains the authority for set counts and comparisons. */
internal fun developmentSetSummary(suggestion: DevelopmentSetSuggestion): String = when {
    suggestion.suggestedSets == null -> "최근 세트 구성 확인"
    suggestion.suggestedSets == suggestion.baselineSets -> "${suggestion.suggestedSets}세트 유지 제안"
    else -> "${suggestion.baselineSets} → ${suggestion.suggestedSets}세트 제안"
}
