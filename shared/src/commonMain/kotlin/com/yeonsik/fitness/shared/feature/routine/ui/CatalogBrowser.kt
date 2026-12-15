package com.yeonsik.fitness.shared.feature.routine.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.yeonsik.fitnessapp.core.ui.FitnessOutlinedButton
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing

@Composable
internal fun CatalogBrowser(
    catalog: List<CatalogChoice>,
    pending: List<CatalogChoice>,
    saving: Boolean,
    onSelect: (CatalogChoice) -> Unit,
    searchField: @Composable (String, (String) -> Unit, Modifier) -> Unit,
    modifier: Modifier = Modifier
) {
    var draft by remember { mutableStateOf("") }
    var filters by remember { mutableStateOf(CatalogFilters()) }
    var expanded by remember { mutableStateOf(false) }
    val primaryOptions = remember(catalog) { catalogPrimaryOptions(catalog) }
    val results = remember(catalog, filters) { catalog.filter(filters::matches) }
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
            Text("종목 ${results.size}개", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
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
                expanded = false
            }, modifier = Modifier.testTag("catalog-reset")) { Text("필터 초기화") }
        }
        key(filters, expanded) {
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
                items(results, key = { it.id }) { item ->
                    val available = canQueueCatalogChoice(item.id, pendingIds)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.name, Modifier.weight(1f))
                        CatalogSelectionButton(item.displayName, if (available) "선택" else "선택됨",
                            enabled = available && !saving, selected = !available,
                            modifier = Modifier.testTag("catalog-select-${item.id}")) { onSelect(item) }
                    }
                }
            }
        }
    }
}
