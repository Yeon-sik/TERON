package com.yeonsik.fitness.shared.feature.routine.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yeonsik.fitness.shared.feature.exercise.model.BodyPart
import com.yeonsik.fitnessapp.exercise.UiEquipmentCategory
import com.yeonsik.fitnessapp.core.ui.FitnessOutlinedButton
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import com.yeonsik.fitnessapp.feature.exercise.ui.CatalogMuscleMap
import com.yeonsik.fitnessapp.feature.exercise.ui.MuscleMapAssets

val CatalogThumbnailSize = 72.dp * 0.7f

@Composable
fun CatalogImageFallback(modifier: Modifier) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "이미지\n없음",
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun CatalogBrowser(
    catalog: List<CatalogChoice>,
    recent: Map<String, String>,
    alreadyAddedIds: Set<String>,
    pending: List<CatalogChoice>,
    saving: Boolean,
    singleSelection: Boolean,
    screenHeight: Dp,
    loadMuscles: () -> MuscleMapAssets,
    onSelect: (CatalogChoice) -> Unit,
    thumbnail: @Composable (id: String, name: String, isFamily: Boolean) -> Unit,
    searchField: @Composable (String, (String) -> Unit, Modifier) -> Unit,
    modifier: Modifier = Modifier
) {
    var draft by remember { mutableStateOf("") }
    var filters by remember { mutableStateOf(CatalogFilters()) }
    var expanded by remember { mutableStateOf(false) }
    val primaryOptions = remember(catalog) { catalogPrimaryOptions(catalog) }
    val index = remember(catalog) { CatalogIndex(catalog) }
    var sortByRecent by remember { mutableStateOf(true) }
    val results = remember(index, filters, recent, sortByRecent) {
        index.search(filters, recent, sortByRecent)
    }
    var openGroup by remember(results) { mutableStateOf<CatalogGroup?>(null) }
    val pendingIds = pending.map { it.id }
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.small)) {
            searchField(draft, { draft = it }, Modifier.weight(1f))
            FitnessOutlinedButton(onClick = {
                filters = filters.copy(query = draft.trim())
                expanded = false
            }) { Text("검색") }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${results.size}개 운동 그룹", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.testTag("catalog-filters")) {
                Text(when {
                    expanded -> "필터 닫기"
                    filters.activeCount > 0 -> "필터 ${filters.activeCount}"
                    else -> "필터"
                })
            }
            TextButton(onClick = {
                draft = ""
                filters = CatalogFilters()
                sortByRecent = true
                expanded = false
            }, modifier = Modifier.testTag("catalog-reset")) { Text("필터 초기화") }
        }
        CatalogSortRow(sortByRecent, onSortChange = { sortByRecent = it })
        key(filters, expanded, sortByRecent) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                if (expanded) {
                    item {
                        CatalogFilterRows(
                            bodyPart = filters.bodyPart,
                            primaryPart = filters.primaryPart,
                            primaryOptions = primaryOptions,
                            equipment = filters.equipment,
                            onBodyPart = { filters = filters.copy(bodyPart = it) },
                            onPrimaryPart = { filters = filters.copy(primaryPart = it) },
                            onEquipment = { filters = filters.copy(equipment = it) }
                        )
                    }
                }
                if (results.isEmpty()) {
                    item { Text("검색 결과가 없습니다. 검색어나 필터를 바꿔 보세요.") }
                }
                if (expanded) {
                    item {
                        CatalogMuscleMap(
                            filters.primaryPart, primaryOptions.toMap(), screenHeight,
                            onSelect = { filters = filters.selectMuscle(it, catalog) },
                            onClearSelection = { filters = filters.selectMuscle(null, catalog) },
                            load = loadMuscles
                        )
                    }
                }
                items(results, key = { it.id }) { group ->
                    val single = group.choices.singleOrNull()
                    if (single != null) {
                        val selected = single.id in pendingIds
                        ChoiceRow(single, selected, enabled = !selected && !saving,
                            alreadyAdded = single.id in alreadyAddedIds, thumbnail = thumbnail) {
                            onSelect(single)
                        }
                    } else {
                        val count = group.choices.count { it.id in pendingIds }
                        val bodyPart = BodyPart.fromId(group.choices.first().bodyPartId)?.labelKo
                        val subtitle = listOfNotNull(
                            bodyPart, "${group.choices.size}개 변형", if (count > 0) "${count}개 담김" else null
                        ).joinToString(" · ")
                        CatalogRow(group.name, subtitle, image = { thumbnail(group.id, group.name, true) }) {
                            CatalogSelectionButton(group.name, enabled = !saving, selected = count > 0, opensVariants = true,
                                modifier = Modifier.testTag("catalog-family-${group.id}")) {
                                openGroup = group
                            }
                        }
                    }
                }
            }
        }
    }
    openGroup?.let { group ->
        val dismiss = { openGroup = null }
        var candidate by remember(group.id) { mutableStateOf<CatalogChoice?>(null) }
        CatalogVariantSheet(
            familyId = group.id,
            title = group.name,
            choices = group.choices,
            choiceId = { it.id },
            screenHeight = screenHeight,
            onDismiss = dismiss,
            footer = {
                if (singleSelection) {
                    FitnessOutlinedButton(
                        onClick = { candidate?.let(onSelect); dismiss() },
                        modifier = Modifier.fillMaxWidth().padding(bottom = FitnessSpacing.card),
                        enabled = candidate != null && !saving
                    ) { Text("이 변형으로 선택") }
                } else {
                    CatalogVariantsDone(pending.size, onClick = dismiss)
                }
            }
        ) { item ->
            val selected = if (singleSelection) candidate?.id == item.id else item.id in pendingIds
            ChoiceRow(item, selected, enabled = !saving,
                alreadyAdded = item.id in alreadyAddedIds, thumbnail = thumbnail) {
                if (singleSelection) candidate = item else onSelect(item)
            }
        }
    }
}

@Composable
private fun ChoiceRow(
    item: CatalogChoice, selected: Boolean, enabled: Boolean, alreadyAdded: Boolean,
    thumbnail: @Composable (id: String, name: String, isFamily: Boolean) -> Unit,
    onClick: () -> Unit
) {
    val subtitle = listOfNotNull(
        BodyPart.fromId(item.bodyPartId)?.labelKo,
        item.primaryPartLabel.takeIf { it.isNotBlank() },
        UiEquipmentCategory.fromEquipmentVariant(item.equipmentVariant).labelKo()
    ).joinToString(" · ")
    CatalogRow(item.displayName, subtitle, image = { thumbnail(item.id, item.name, false) }) {
        CatalogSelectionButton(
            item.displayName, enabled = enabled, selected = selected, alreadyAdded = alreadyAdded,
            modifier = Modifier.testTag("catalog-select-${item.id}"), onClick = onClick
        )
    }
}

@Composable
private fun CatalogRow(title: String, detail: String, image: @Composable () -> Unit, action: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = FitnessSpacing.small),
        horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.small),
        verticalAlignment = Alignment.CenterVertically
    ) {
        image()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        action()
    }
}
