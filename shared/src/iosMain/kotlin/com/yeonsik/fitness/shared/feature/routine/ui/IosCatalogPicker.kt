package com.yeonsik.fitness.shared.feature.routine.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.core.ui.IosLabeledTextField
import com.yeonsik.fitness.shared.feature.settings.IosFitnessTheme
import com.yeonsik.fitnessapp.core.ui.FitnessOutlinedButton
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import platform.UIKit.UIViewController

fun makeCatalogPickerViewController(
    catalog: List<CatalogChoice>, singleSelection: Boolean, onSaved: () -> Unit,
    onSave: (List<String>, IosRoutineRenameReply) -> Unit
): UIViewController = ComposeUIViewController {
    IosFitnessTheme {
        var draft by remember { mutableStateOf("") }
        var query by remember { mutableStateOf("") }
        var pending by remember { mutableStateOf(emptyList<CatalogChoice>()) }
        var saving by remember { mutableStateOf(false) }
        var saveFailure by remember { mutableStateOf<String?>(null) }
        val results = remember(catalog, query) { catalog.filter {
            it.name.contains(query, ignoreCase = true) || it.englishName.contains(query, ignoreCase = true)
        } }
        Surface {
            Column(Modifier.fillMaxSize().padding(FitnessSpacing.card)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IosLabeledTextField(draft, { draft = it }, "종목 검색", Modifier.weight(1f))
                    FitnessOutlinedButton(onClick = { query = draft.trim() }) { Text("검색") }
                }
                if (results.isEmpty()) Text("검색 결과가 없습니다.")
                LazyColumn(Modifier.weight(1f)) {
                    items(results, key = { it.id }) { item ->
                        val available = canQueueCatalogChoice(item.id, pending.map { it.id })
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.name, Modifier.weight(1f))
                            CatalogSelectionButton(item.displayName, if (available) "선택" else "선택됨",
                                enabled = available && !saving, selected = !available,
                                modifier = Modifier.testTag("catalog-select-${item.id}")) {
                                pending = if (singleSelection) listOf(item) else pending + item
                            }
                        }
                    }
                }
                saveFailure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                CatalogPendingSelection(pending, saving, { id -> pending = pending.filterNot { it.id == id } }) {
                    if (!saving) {
                        saving = true
                        saveFailure = null
                        onSave(pending.map { it.id }, object : IosRoutineRenameReply {
                            override fun finish(error: String?) {
                                saving = false
                                if (error == null) onSaved() else saveFailure = error
                            }
                        })
                    }
                }
            }
        }
    }
}
