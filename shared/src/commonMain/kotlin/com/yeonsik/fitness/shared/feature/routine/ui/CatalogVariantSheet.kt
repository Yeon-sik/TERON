package com.yeonsik.fitness.shared.feature.routine.ui

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> CatalogVariantSheet(
    familyId: String,
    title: String,
    choices: List<T>,
    screenHeight: Dp,
    choiceId: (T) -> String,
    onDismiss: () -> Unit,
    footer: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    row: @Composable (T) -> Unit
) {
    // Keep the picker stationary during list overscroll. Only the handle and scrim dismiss it.
    val boundary = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
                Offset(0f, available.y)

            override suspend fun onPostFling(consumed: Velocity, available: Velocity) =
                Velocity(0f, available.y)
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = { BottomSheetDefaults.DragHandle(Modifier.testTag("exercise-variant-handle")) }
    ) {
        Column(
            Modifier.fillMaxWidth()
                .heightIn(max = screenHeight * 0.84f)
                .nestedScroll(boundary)
                .pointerInput(familyId) { detectVerticalDragGestures { change, _ -> change.consume() } }
                .padding(horizontal = FitnessSpacing.card)
        ) {
            Text("$title 변형 선택", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("${choices.size}개 변형", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(FitnessSpacing.small))
            LazyColumn(
                modifier = Modifier.fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = screenHeight * 0.56f)
                    .testTag("exercise-variant-list")
                    .semantics { contentDescription = "$title 변형 목록" },
                contentPadding = PaddingValues(bottom = FitnessSpacing.small),
                verticalArrangement = Arrangement.spacedBy(FitnessSpacing.gap)
            ) {
                items(choices, key = choiceId) { row(it) }
            }
            footer()
        }
    }
}

@Composable
fun CatalogVariantsDone(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, modifier = modifier.fillMaxWidth().testTag("catalog-variants-done")) {
        Text("선택 완료 · ${count}개 담김")
    }
}
