package com.yeonsik.fitnessapp.feature.exercise.ui

import androidx.compose.ui.graphics.ImageBitmap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Exercises native Compose PathHitTester with synthetic paths and no real health records. */
class CatalogMuscleHitTest {
    @Test fun mirroredTapPrefersVisibleLayerOnlyOnTheRequiredSide() {
        val manifest = """
            {"canvas":{"width":100,"height":100},"exerciseGroups":{"a":["f"],"b":["d"]},
             "layers":[
               {"id":"d","view":"front","kind":"deep_projection","paths":["M10 10 L20 10 L20 20 L10 20 Z"]},
               {"id":"f","view":"front","mirror":true,"paths":["M5 5 L25 5 L25 25 L5 25 Z"]}
             ]}
        """.trimIndent()
        val map = MuscleMapAssets.decode(manifest) { ImageBitmap(8, 8) }
        val groups = setOf("a", "b")
        assertEquals("a", map.groupAt("front", 15, 15, groups))
        assertEquals("a", map.groupAt("front", 85, 15, groups))
        assertEquals("b", map.groupAt("front", 15, 15, setOf("b")))
        assertNull(map.groupAt("back", 15, 15, groups))
        assertNull(map.groupAt("front", 50, 15, groups))
        assertNull(map.groupAt("front", -1, 15, groups))
    }
}
