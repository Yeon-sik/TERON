package com.yeonsik.fitnessapp.feature.cardio.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.yeonsik.fitness.shared.feature.cardio.model.CardioActivityType
import com.yeonsik.fitness.shared.feature.cardio.model.CardioEnvironment
import com.yeonsik.fitness.shared.feature.cardio.ui.CardioStartForm
import com.yeonsik.fitnessapp.R
import com.yeonsik.fitnessapp.core.ui.FitnessHeader

/** Rendering-only boundary: no repository, navigation owner, or ViewModel is required. */
@Composable
internal fun CardioStartContent(
    state: CardioStartUiState,
    onSearch: (String) -> Unit,
    onSelectActivity: (CardioActivityType) -> Unit,
    onSelectEnvironment: (CardioEnvironment) -> Unit,
    onStart: (CardioActivityType, CardioEnvironment) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    starting: Boolean = false
) {
    CardioStartForm(state, onSearch, onSelectActivity, onSelectEnvironment, onStart, modifier, starting,
        header = { FitnessHeader("유산소", back = onBack) },
        activityIcon = { type ->
            Icon(painterResource(cardioIconResources[type.id] ?: R.drawable.ic_cardio_running), null,
                Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        })
}

private val cardioIconResources = mapOf(
    "walking" to R.drawable.ic_cardio_walking, "running" to R.drawable.ic_cardio_running,
    "cycling" to R.drawable.ic_cardio_cycling, "stair_stepper" to R.drawable.ic_cardio_stair_stepper,
    "rowing" to R.drawable.ic_cardio_rowing, "elliptical" to R.drawable.ic_cardio_elliptical
)
