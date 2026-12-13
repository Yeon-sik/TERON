package com.yeonsik.fitness.shared.feature.cardio.ui

import com.yeonsik.fitness.shared.feature.cardio.model.CardioActivityType
import com.yeonsik.fitness.shared.feature.cardio.model.CardioEnvironment

/** Pure selection/search policy, shared by the screen holder and its plain content. */
data class CardioStartUiState(
    val ownerId: String = "",
    val query: String = "",
    val selectedActivity: CardioActivityType? = null,
    val environment: CardioEnvironment? = null,
    val lastStartedAt: Map<String, Long> = emptyMap(),
    val loading: Boolean = true,
    val notice: String? = null
) {
    val activities: List<CardioActivityType> get() = CardioActivityType.entries
        .filter { type -> query.trim().let { search ->
            search.isEmpty() || (listOf(type.labelKo, type.id) + type.searchAliases)
                .any { it.contains(search, ignoreCase = true) }
        } }
        .sortedWith(compareByDescending<CardioActivityType> { lastStartedAt[it.id] ?: Long.MIN_VALUE }
            .thenBy { it.labelKo })

    val canStart: Boolean get() = !loading && selectedActivity != null && environment != null
        && selectedActivity.supportsEnvironment(environment)

    fun select(type: CardioActivityType): CardioStartUiState = copy(
        selectedActivity = type,
        environment = if (type.supportsOutdoorGps) null else CardioEnvironment.INDOOR
    )
}
