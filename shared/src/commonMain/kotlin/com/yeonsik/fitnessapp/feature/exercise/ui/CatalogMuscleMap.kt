package com.yeonsik.fitnessapp.feature.exercise.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathHitTester
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import com.yeonsik.fitnessapp.core.ui.FitnessCard
import com.yeonsik.fitnessapp.core.ui.FitnessOutlinedButton
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import com.yeonsik.fitnessapp.core.ui.LocalFitnessColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import kotlin.math.roundToInt

@Composable
fun CatalogMuscleMap(
    selected: String?,
    options: Map<String, String>,
    screenHeight: Dp,
    onSelect: (String) -> Unit,
    onClearSelection: () -> Unit,
    load: () -> MuscleMapAssets
) {
    val loaded by produceState<Result<MuscleMapAssets>?>(initialValue = null) {
        value = withContext(Dispatchers.Default) { runCatching(load) }
    }
    val assets = loaded?.getOrNull()
    val available = options.keys
    val selectedLabel = selected?.let(options::get)

    FitnessCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(FitnessSpacing.card),
                verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)
            ) {
                Text("그림에서 근육 선택", style = MaterialTheme.typography.titleMedium)
                Text(
                    "앞면·뒷면에서 근육을 누르면 주요 세부 부위가 설정됩니다.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            BoxWithConstraints(
                Modifier.fillMaxWidth().padding(horizontal = FitnessSpacing.micro)
            ) {
                val imageRatio = (assets?.width?.toFloat() ?: 2f) / (assets?.height ?: 3)
                val sideWidth = minOf(
                    (maxWidth - FitnessSpacing.micro) / 2,
                    screenHeight * 0.4f * imageRatio
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    for ((view, label) in listOf("front" to "앞면", "back" to "뒷면")) {
                        Column(
                            Modifier.width(sideWidth),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(FitnessSpacing.micro)
                        ) {
                            Text(label, style = MaterialTheme.typography.labelLarge)
                            if (assets != null) {
                                MuscleMapSide(
                                    label, view, sideWidth, assets,
                                    selected, available, onSelect
                                )
                            } else {
                                val message = if (loaded == null) "불러오는 중" else "표시할 수 없음"
                                MuscleMapPlaceholder(sideWidth, message)
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(FitnessSpacing.card),
                horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.small),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "선택된 부위: ${selectedLabel ?: "없음"}",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge
                )
                FitnessOutlinedButton(onClick = onClearSelection) { Text("초기화") }
            }
        }
    }
}

@Composable
private fun MuscleMapPlaceholder(width: Dp, message: String) {
    Box(
        Modifier.width(width).aspectRatio(2f / 3f),
        contentAlignment = Alignment.Center
    ) {
        Text(message, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun MuscleMapSide(
    label: String,
    view: String,
    width: Dp,
    assets: MuscleMapAssets,
    selectedGroup: String?,
    available: Set<String>,
    onSelect: (String) -> Unit
) {
    val highlight = LocalFitnessColors.current.action.copy(alpha = 130f / 255)
    val select by rememberUpdatedState(onSelect)
    Box(
        Modifier
            .width(width)
            .aspectRatio(assets.width.toFloat() / assets.height)
            .testTag("catalog-muscle-" + view)
            .pointerInput(assets, view, available) {
                detectTapGestures { position ->
                    val x = position.x * assets.width / size.width
                    val y = position.y * assets.height / size.height
                    assets.groupAt(view, x.roundToInt(), y.roundToInt(), available)
                        ?.let(select)
                }
            }
    ) {
        Image(
            bitmap = assets.image(view),
            contentDescription = "$label 근육 지도",
            modifier = Modifier.matchParentSize()
        )
        if (selectedGroup != null) {
            Canvas(Modifier.matchParentSize()) {
                scale(size.width / assets.width, size.height / assets.height, Offset.Zero) {
                    assets.pathsForGroup(view, selectedGroup).forEach { drawPath(it, highlight) }
                }
            }
        }
    }
}

fun groupForMuscleLayer(
    layerId: String,
    groups: Map<String, List<String>>,
    available: Set<String>
): String? = groups.entries
    .asSequence()
    .filter { (group, layers) -> group in available && layerId in layers }
    .minWithOrNull(compareBy<Map.Entry<String, List<String>>> { it.value.size }.thenBy { it.key })
    ?.key

class MuscleMapAssets private constructor(
    val width: Int,
    val height: Int,
    private val front: ImageBitmap,
    private val back: ImageBitmap,
    private val layers: List<Layer>,
    private val groups: Map<String, List<String>>
) {
    private class Layer(
        val id: String,
        val view: String,
        val kind: String,
        val path: Path,
        val hit: PathHitTester = PathHitTester().apply { updatePath(path) }
    )

    internal fun image(view: String): ImageBitmap = if (view == "front") front else back

    internal fun pathsForGroup(view: String, group: String): List<Path> {
        val selected = groups[group].orEmpty()
        return layers.filter { it.view == view && it.id in selected }.map { it.path }
    }

    internal fun groupAt(view: String, x: Int, y: Int, available: Set<String>): String? {
        if (x !in 0 until width || y !in 0 until height) return null
        val point = Offset(x.toFloat(), y.toFloat())
        return layers.asSequence()
            .filter { it.view == view && point in it.hit }
            .mapNotNull { groupForMuscleLayer(it.id, groups, available) }
            .firstOrNull()
    }

    companion object {
        fun decode(manifest: String, image: (String) -> ImageBitmap): MuscleMapAssets {
            val document = Json.parseToJsonElement(manifest).jsonObject
            val canvas = document.getValue("canvas").jsonObject
            val width = canvas.getValue("width").jsonPrimitive.int
            val height = canvas.getValue("height").jsonPrimitive.int
            require(width > 0 && height > 0)
            val groups = document.getValue("exerciseGroups").jsonObject.mapValues { (_, value) ->
                value.jsonArray.map { it.jsonPrimitive.content }
            }
            val layers = document.getValue("layers").jsonArray.mapNotNull { element ->
                val entry = element.jsonObject
                val view = entry.getValue("view").jsonPrimitive.content
                if (view != "front" && view != "back") return@mapNotNull null
                val path = Path()
                for (shape in entry.getValue("paths").jsonArray) {
                    val data = shape.jsonPrimitive.content
                    path.addPath(parseMusclePath(data))
                    if (entry["mirror"]?.jsonPrimitive?.booleanOrNull == true) {
                        path.addPath(parseMusclePath(data, width))
                    }
                }
                if (path.isEmpty) return@mapNotNull null
                Layer(entry.getValue("id").jsonPrimitive.content, view, entry["kind"]?.jsonPrimitive?.content.orEmpty(), path)
            }.sortedWith(compareBy<Layer> { if (it.kind == "deep_projection") 1 else 0 }
                .thenBy { it.path.getBounds().let { box -> box.width * box.height } })
            require(layers.isNotEmpty())
            return MuscleMapAssets(width, height, image("front"), image("back"), layers, groups)
        }
    }
}

/** Style-4 layer paths use only absolute M, L, C and Z commands. Unknown commands fail closed. */
private fun parseMusclePath(data: String, mirrorWidth: Int? = null): Path {
    val tokens = Regex("[MLCZ]|-?\\d+(?:\\.\\d+)?").findAll(data).map { it.value }.toList()
    val path = Path()
    var index = 0
    fun number(): Float = tokens.getOrNull(index++)?.toFloatOrNull()
        ?: error("Invalid style-4 path")
    fun x() = if (mirrorWidth == null) number() else mirrorWidth - number()
    while (index < tokens.size) {
        when (tokens[index++]) {
            "M" -> path.moveTo(x(), number())
            "L" -> path.lineTo(x(), number())
            "C" -> path.cubicTo(x(), number(), x(), number(), x(), number())
            "Z" -> path.close()
            else -> error("Unsupported style-4 path command")
        }
    }
    return path
}
