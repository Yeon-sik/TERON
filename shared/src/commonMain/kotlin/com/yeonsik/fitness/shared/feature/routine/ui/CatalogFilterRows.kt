package com.yeonsik.fitness.shared.feature.routine.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yeonsik.fitness.shared.feature.exercise.model.BodyPart
import com.yeonsik.fitnessapp.core.ui.FitnessCard
import com.yeonsik.fitnessapp.core.ui.FitnessOutlinedButton
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import com.yeonsik.fitnessapp.exercise.UiEquipmentCategory

@Composable
fun CatalogSortRow(
    sortByRecent: Boolean,
    onSortChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.small),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("정렬", style = MaterialTheme.typography.labelLarge)
        FitnessOutlinedButton(
            onClick = { onSortChange(true) },
            modifier = Modifier.testTag("catalog-sort-recent"),
            selected = sortByRecent
        ) { Text("최근 사용") }
        FitnessOutlinedButton(
            onClick = { onSortChange(false) },
            modifier = Modifier.testTag("catalog-sort-name"),
            selected = !sortByRecent
        ) { Text("이름") }
    }
}

@Composable
fun CatalogFilterRows(
    bodyPart: BodyPart?,
    primaryPart: String?,
    primaryOptions: List<Pair<String, String>>,
    equipment: UiEquipmentCategory?,
    onBodyPart: (BodyPart?) -> Unit,
    onPrimaryPart: (String?) -> Unit,
    onEquipment: (UiEquipmentCategory?) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)) {
        FilterPopupRow("부위", BodyPart.entries.map { it.id to it.labelKo }, bodyPart?.id, "catalog-body") {
            onBodyPart(BodyPart.fromId(it))
        }
        FilterPopupRow("주요 세부 부위", primaryOptions, primaryPart, "catalog-primary", onPrimaryPart)
        FilterPopupRow("기구", UiEquipmentCategory.entries.map { it.id() to it.labelKo() },
            equipment?.id(), "catalog-equipment") { id ->
            onEquipment(UiEquipmentCategory.entries.firstOrNull { it.id() == id })
        }
    }
}

@Composable
private fun FilterPopupRow(
    title: String,
    options: List<Pair<String, String>>,
    selectedId: String?,
    tag: String,
    onSelect: (String?) -> Unit
) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    val selectedLabel = options.firstOrNull { it.first == selectedId }?.second
        ?: if (selectedId == null) "전체" else "알 수 없음"

    FitnessCard(Modifier.fillMaxWidth().testTag(tag), onClick = { isOpen = true }) {
        Row(
            Modifier.fillMaxWidth().padding(FitnessSpacing.card),
            horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.small),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Text(
                selectedLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }

    if (isOpen) {
        AlertDialog(
            onDismissRequest = { isOpen = false },
            title = { Text(title) },
            text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    item {
                        FilterPopupOption(
                            label = "전체",
                            tag = "$tag-all",
                            selected = selectedId == null,
                            onClick = {
                                isOpen = false
                                onSelect(null)
                            }
                        )
                    }
                    items(options, key = { it.first }) { (id, label) ->
                        FilterPopupOption(
                            label = label,
                            tag = "$tag-$id",
                            selected = selectedId == id,
                            onClick = {
                                isOpen = false
                                onSelect(id)
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { isOpen = false }) { Text("닫기") }
            }
        )
    }
}

@Composable
private fun FilterPopupOption(
    label: String,
    tag: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().testTag(tag).clickable(onClick = onClick)
            .padding(horizontal = FitnessSpacing.micro, vertical = FitnessSpacing.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.small)
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        RadioButton(selected = selected, onClick = null)
    }
}
