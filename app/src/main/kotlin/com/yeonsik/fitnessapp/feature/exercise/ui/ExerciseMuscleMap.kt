package com.yeonsik.fitnessapp.feature.exercise.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun ExerciseMuscleMap(
    state: ExercisePickerUiState.Ready,
    onSelect: (String) -> Unit,
    onClearSelection: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    CatalogMuscleMap(
        state.primarySubPart, state.availablePrimarySubParts.associate { it.id to it.label },
        LocalConfiguration.current.screenHeightDp.dp, onSelect, onClearSelection
    ) { AndroidMuscleAssets.load(context) }
}

private object AndroidMuscleAssets {
    @Volatile private var cached: MuscleMapAssets? = null

    fun load(context: Context): MuscleMapAssets =
        cached ?: synchronized(this) {
            cached ?: read(context).also { cached = it }
        }

    private fun read(context: Context): MuscleMapAssets {
        val json = context.assets.open("exercise_muscle/muscle-layers.json").bufferedReader().use { it.readText() }
        return MuscleMapAssets.decode(json) { side ->
            val options = BitmapFactory.Options().apply { inSampleSize = 2; inScaled = false }
            context.assets.open("exercise_muscle/source/$side-master.png").use {
                checkNotNull(BitmapFactory.decodeStream(it, null, options)).asImageBitmap()
            }
        }
    }
}
