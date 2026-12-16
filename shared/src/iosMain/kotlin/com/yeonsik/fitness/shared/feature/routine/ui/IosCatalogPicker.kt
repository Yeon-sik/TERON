package com.yeonsik.fitness.shared.feature.routine.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.core.ui.IosLabeledTextField
import com.yeonsik.fitness.shared.feature.settings.IosFitnessTheme
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import platform.UIKit.UIViewController

fun makeCatalogPickerViewController(
    catalog: List<CatalogChoice>, recent: Map<String, String>, alreadyAddedIds: Set<String>,
    singleSelection: Boolean, onSaved: () -> Unit,
    onSave: (List<String>, IosRoutineRenameReply) -> Unit
): UIViewController = ComposeUIViewController {
    IosFitnessTheme {
        var pending by remember { mutableStateOf(emptyList<CatalogChoice>()) }
        var saving by remember { mutableStateOf(false) }
        var saveFailure by remember { mutableStateOf<String?>(null) }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val screenHeight = maxHeight
            Surface {
                Column(Modifier.fillMaxSize().padding(FitnessSpacing.card)) {
                    CatalogBrowser(
                        catalog = catalog,
                        recent = recent,
                        alreadyAddedIds = alreadyAddedIds,
                        pending = pending,
                        saving = saving,
                        singleSelection = singleSelection,
                        screenHeight = screenHeight,
                        onSelect = { item ->
                            pending = toggleCatalogChoice(pending, item, singleSelection, alreadyAddedIds)
                        },
                        searchField = { draft, edit, modifier ->
                            IosLabeledTextField(draft, edit, "종목 검색", modifier)
                        },
                        modifier = Modifier.weight(1f)
                    )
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
}
