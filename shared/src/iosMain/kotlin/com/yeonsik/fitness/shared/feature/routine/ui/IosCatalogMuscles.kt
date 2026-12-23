@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.yeonsik.fitness.shared.feature.routine.ui

import androidx.compose.ui.graphics.toComposeImageBitmap
import com.yeonsik.fitnessapp.feature.exercise.ui.MuscleMapAssets
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Image
import platform.Foundation.NSBundle
import platform.Foundation.NSFileManager
import platform.posix.memcpy

private fun bytes(name: String, type: String): ByteArray {
    val path = checkNotNull(NSBundle.mainBundle.pathForResource(name, type, "WorkoutSummary/Muscles"))
    val data = checkNotNull(NSFileManager.defaultManager.contentsAtPath(path))
    require(data.length in 1uL..8_388_608uL)
    return ByteArray(data.length.toInt()).also { result ->
        result.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
    }
}

private val muscleAssets by lazy {
    MuscleMapAssets.decode(bytes("muscle-layers", "json").decodeToString()) { side ->
        Image.makeFromEncoded(bytes("$side-master", "png")).toComposeImageBitmap()
    }
}

internal fun loadCatalogMuscles(): MuscleMapAssets = muscleAssets
