package com.yeonsik.fitness.shared.feature.routine.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yeonsik.fitnessapp.core.ui.FitnessOutlinedButton
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing

data class CatalogChoice(
    val id: String,
    val name: String,
    val displayName: String,
    val englishName: String,
    val bodyPartId: String = "",
    val primaryPartId: String = "",
    val primaryPartLabel: String = "",
    val equipmentVariant: String = "",
    val familyId: String = id,
    val familyName: String = name,
    val familyEnglishName: String = "",
    val aliases: List<String> = emptyList(),
    val exactAliases: List<String> = emptyList()
)

fun canQueueCatalogChoice(id: String, pendingIds: List<String>): Boolean =
    id.isNotBlank() && id !in pendingIds

internal fun toggleCatalogChoice(
    pending: List<CatalogChoice>, choice: CatalogChoice, singleSelection: Boolean,
    alreadyAddedIds: Set<String> = emptySet()
): List<CatalogChoice> = when {
    choice.id in alreadyAddedIds || choice.id.isBlank() -> pending
    singleSelection -> listOf(choice)
    pending.any { it.id == choice.id } -> pending.filterNot { it.id == choice.id }
    else -> pending + choice
}

@Composable
fun CatalogSelectionButton(
    title: String,
    enabled: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    alreadyAdded: Boolean = false,
    opensVariants: Boolean = false,
    onClick: () -> Unit
) {
    val actionLabel = when {
        opensVariants -> "변형 선택"
        alreadyAdded -> "추가됨"
        selected -> "선택됨"
        else -> "선택"
    }
    val canSelect = enabled && !alreadyAdded
    FitnessOutlinedButton(onClick = onClick, enabled = canSelect, selected = selected,
        modifier = modifier.semantics {
            contentDescription = "$title $actionLabel"
            if (!canSelect) disabled()
        }) { Text(actionLabel) }
}

@Composable
fun CatalogPendingSelection(
    pending: List<CatalogChoice>, saving: Boolean, remove: (String) -> Unit, confirm: () -> Unit
) {
    if (pending.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(FitnessSpacing.small).testTag("exercise-picker-pending"),
        verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)) {
        Text("추가할 운동 · ${pending.size}개", style = MaterialTheme.typography.titleSmall)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 140.dp)) {
            items(pending, key = { it.id }) { choice ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(choice.displayName, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { remove(choice.id) }, enabled = !saving,
                        modifier = Modifier.testTag("catalog-pending-remove-${choice.id}")
                            .semantics { contentDescription = "${choice.name} 목록에서 빼기" }) {
                        Text("빼기")
                    }
                }
            }
        }
        FitnessOutlinedButton(onClick = confirm, modifier = Modifier.fillMaxWidth()
            .testTag("exercise-picker-confirm"), enabled = !saving) {
            Text(if (saving) "추가 중…" else "${pending.size}개 종목 추가")
        }
    }
}
