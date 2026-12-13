package com.yeonsik.fitnessapp.feature.workout.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yeonsik.fitnessapp.core.ui.*

@Composable
fun WorkoutOverviewHeading(text: String) {
    Text(text, Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp))
}

@Composable
fun WorkoutOverviewAction(
    label: String,
    supportingText: String,
    icon: ImageVector,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    inProgress: Boolean = false
) {
    val colors = LocalFitnessColors.current
    val scheme = MaterialTheme.colorScheme
    val description = if (LocalDensity.current.fontScale > 1.3f) {
        supportingText.replace(" · ", "\n")
    } else supportingText
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = if (inProgress) 96.dp else 80.dp)
            .testTag("fitness-action-$tag")
            .semantics { if (inProgress) stateDescription = "진행 중" },
        shape = FitnessShape.card,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (inProgress) colors.action else scheme.surface,
            contentColor = if (inProgress) colors.onAction else scheme.onSurface
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(icon, contentDescription = null, Modifier.size(24.dp),
                tint = if (inProgress) colors.onAction else colors.action)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, Modifier.testTag("fitness-title-$tag"),
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 26.sp))
                Text(description, Modifier.testTag("fitness-description-$tag"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (inProgress) colors.onAction else scheme.onSurfaceVariant)
            }
            Icon(FitnessActionNextIcon, contentDescription = null, Modifier.size(20.dp))
        }
    }
}
