package com.yeonsik.fitnessapp.feature.home.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitnessapp.core.ui.FitnessCard
import com.yeonsik.fitnessapp.core.ui.FitnessSection
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import com.yeonsik.fitnessapp.feature.home.model.HomeActivityCell
import com.yeonsik.fitnessapp.feature.home.model.HomeActivityCellState
import com.yeonsik.fitnessapp.feature.home.model.HomeActivityCoveragePolicyV1
import com.yeonsik.fitnessapp.feature.home.model.HomeActivityKind
import com.yeonsik.fitnessapp.feature.home.model.HomeActivityWindow
import com.yeonsik.fitnessapp.feature.home.model.HomeActivityWindowPolicy
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number
import kotlin.math.ceil

typealias HomePreviewSheet = @Composable (dismiss: () -> Unit, content: @Composable () -> Unit) -> Unit

// A single cyan on white was almost indistinguishable from the empty cell.
private val activityCoverage: Color
    @Composable get() = if (MaterialTheme.colorScheme.surface.luminance() > 0.5f)
        Color(0xFF007580) else Color(0xFF42DFE6)


/** Plain state/callback rendering; loading, paging and cache ownership stay in HomeViewModel. */
@Composable
fun HomeActivityHistorySection(
    state: HomeActivityUiState,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSelectPage: (Int) -> Unit,
    onRetry: () -> Unit,
    dayDetails: HomeActivityDayDetailsUiState = HomeActivityDayDetailsUiState.Idle,
    onSelectDate: (String) -> Unit = {},
    onOpenRecords: (String) -> Unit = {},
    preferredMassUnit: MassUnit = MassUnit.KG,
    modifier: Modifier = Modifier,
    previewSheet: HomePreviewSheet? = null
) {
    val page = when (state) {
        is HomeActivityUiState.Ready -> state
        is HomeActivityUiState.Loading -> state.previous
        is HomeActivityUiState.Error -> state.previous
        else -> null
    }
    var selectedDate by rememberSaveable(page?.identity) { mutableStateOf<String?>(null) }
    Column(
        modifier.then(
            if (selectedDate != null) Modifier.clickable { selectedDate = null } else Modifier
        ).testTag("home-activity-history")
    ) {
        FitnessSection("활동 내역") {
            FitnessCard {
                Box(Modifier.padding(FitnessSpacing.card)) {
                    if (page != null) {
                        val interactive = state is HomeActivityUiState.Ready
                        // Keep the measured page while a read is pending so verticalScroll cannot clamp upward.
                        Column(
                            Modifier.fillMaxWidth().then(
                                if (interactive) Modifier else Modifier
                                    .graphicsLayer { alpha = 0f }
                                    .clearAndSetSemantics { }
                            ),
                            verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)
                        ) {
                            ActivityWindowNavigation(
                                page.window,
                                onPrevious,
                                onNext,
                                onSelectPage,
                                interactive
                            )
                            key(page.identity) {
                                HomeActivityOverview(page.cells, interactive, previewSheet) { date ->
                                    if (selectedDate != date) onSelectDate(date)
                                    selectedDate = date
                                }
                            }
                            ActivityGrid(
                                cells = page.cells,
                                previewSheet = previewSheet,
                                selectedDate = selectedDate.takeIf { interactive },
                                today = page.window.today,
                                ownerId = page.identity.ownerId,
                                dayDetails = dayDetails,
                                preferredMassUnit = preferredMassUnit,
                                onSelectCell = { date ->
                                    selectedDate = if (selectedDate == date) null else date
                                    if (selectedDate != null) onSelectDate(date)
                                },
                                onDismissSelection = { selectedDate = null },
                                onOpenRecords = { date ->
                                    selectedDate = null
                                    onOpenRecords(date)
                                }
                            )
                            ActivityLegend()
                        }
                    }
                    if (state !is HomeActivityUiState.Ready) {
                        Column(
                            if (page != null) Modifier.matchParentSize() else Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small, Alignment.CenterVertically),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            when (state) {
                                is HomeActivityUiState.Empty ->
                                    Text("아직 활동 기록이 없어요.", style = MaterialTheme.typography.bodyMedium)
                                is HomeActivityUiState.Error -> {
                                    Text("활동 내역을 불러오지 못했습니다.", style = MaterialTheme.typography.bodyMedium)
                                    TextButton(onClick = onRetry, modifier = Modifier.testTag("home-activity-retry")) {
                                        Text("다시 시도", color = MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                                else -> Text("활동 내역을 불러오는 중입니다.", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityWindowNavigation(
    window: HomeActivityWindow,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSelectPage: (Int) -> Unit,
    enabled: Boolean
) {
    var expanded by rememberSaveable(window.today.toString(), window.firstRecordedDate.toString()) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            onClick = onPrevious,
            enabled = enabled && window.canGoPrevious,
            modifier = Modifier.width(48.dp).heightIn(min = 48.dp).testTag("home-activity-previous")
                .semantics { contentDescription = "이전 기간" }
        ) { Text("‹", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled && window.canGoPrevious) 1f else 0.38f)) }
        Box(Modifier.weight(1f)) {
            TextButton(
                onClick = { expanded = true },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("home-activity-period")
            ) { Text("${window.periodLabel} ▾", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            DropdownMenu(
                expanded = expanded && enabled,
                onDismissRequest = { expanded = false },
                modifier = Modifier.widthIn(min = 200.dp).heightIn(max = 200.dp)
                    .testTag("home-activity-period-scroll"),
                shape = RoundedCornerShape(12.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                HomeActivityWindowPolicy.windows(window.today, window.firstRecordedDate).forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.periodLabel, style = MaterialTheme.typography.bodyMedium) },
                        onClick = {
                            expanded = false
                            onSelectPage(option.pageOffset)
                        },
                        modifier = Modifier.testTag("home-activity-period-${option.pageOffset}")
                    )
                }
            }
        }
        TextButton(
            onClick = onNext,
            enabled = enabled && window.canGoNext,
            modifier = Modifier.width(48.dp).heightIn(min = 48.dp).testTag("home-activity-next")
                .semantics { contentDescription = "다음 기간" }
        ) { Text("›", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled && window.canGoNext) 1f else 0.38f)) }
    }
}

@Composable
private fun ActivityGrid(
    cells: List<HomeActivityCell>,
    previewSheet: HomePreviewSheet?,
    selectedDate: String?,
    today: LocalDate,
    ownerId: String,
    dayDetails: HomeActivityDayDetailsUiState,
    preferredMassUnit: MassUnit,
    onSelectCell: (String) -> Unit,
    onDismissSelection: () -> Unit,
    onOpenRecords: (String) -> Unit
) {
    val weeks = cells.chunked(7)
    // Visual activity never creates a preview selection or triggers a detail request.
    val activeDate = selectedDate ?: today.toString().takeIf { cells.any { cell -> cell.date == today } }
    Column(
        modifier = Modifier.fillMaxWidth().testTag("home-activity-grid"),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.width(24.dp))
            ActivityMonthLabels(cells.map { it.date }, Modifier.weight(1f))
        }
        listOf("월", "화", "수", "목", "금", "토", "일").forEachIndexed { dayIndex, day ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(day, modifier = Modifier.width(24.dp), style = MaterialTheme.typography.labelSmall)
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    weeks.forEach { week ->
                        val cell = week[dayIndex]
                        ActivityCell(
                            cell = cell,
                            modifier = Modifier.weight(1f).aspectRatio(1f),
                            selected = selectedDate == cell.date.toString(),
                            active = activeDate == cell.date.toString(),
                            isToday = cell.date == today,
                            onClick = { onSelectCell(cell.date.toString()) },
                            preview = if (selectedDate == cell.date.toString()) {
                                {
                                    ActivityDayPreview(
                                        date = cell.date.toString(),
                                        expectedOwnerId = ownerId,
                                        previewSheet = previewSheet,
                                        state = dayDetails,
                                        preferredMassUnit = preferredMassUnit,
                                        onDismissRequest = onDismissSelection,
                                        onOpenRecords = { onOpenRecords(cell.date.toString()) }
                                    )
                                }
                            } else null
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityMonthLabels(dates: List<LocalDate>, modifier: Modifier = Modifier) {
    val months = remember(dates) { HomeActivityWindowPolicy.visibleMonths(dates) }
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelStyle = MaterialTheme.typography.labelSmall
    val gap = 3.dp
    BoxWithConstraints(modifier.heightIn(min = 18.dp)) {
        val columnStep = (maxWidth + gap) / HomeActivityWindowPolicy.WEEKS
        val columnStepPx = with(density) { columnStep.toPx() }.coerceAtLeast(1f)
        val widthsInColumns = months.associate { month ->
            val label = "${month.yearMonth.month.number}월"
            val widthPx = textMeasurer.measure(label, style = labelStyle).size.width
            // The label box below gives the trailing gutter back to the grid. Include
            // that gutter and one rounding pixel before deciding how many columns fit.
            val required = widthPx + with(density) { gap.toPx() } + 1f
            month.yearMonth to ceil(required / columnStepPx).toInt().coerceAtLeast(1)
        }
        val placements = HomeActivityWindowPolicy.placeMonthLabels(months, widthsInColumns)
        placements.forEach { placement ->
            val label = "${placement.yearMonth.month.number}월"
            val width = (columnStep * placement.columnSpan - gap).coerceAtLeast(1.dp)
            Text(
                text = label,
                modifier = Modifier
                    .offset(x = columnStep * placement.firstWeekColumn)
                    .widthIn(max = width)
                    .testTag("home-activity-month-${placement.yearMonth}")
                    .semantics {
                        contentDescription = "${placement.yearMonth.year}년 ${placement.yearMonth.month.number}월"
                    },
                style = labelStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ActivityCell(
    cell: HomeActivityCell,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    active: Boolean = selected,
    isToday: Boolean = false,
    onClick: () -> Unit = {},
    preview: (@Composable () -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(3.dp)
    val alpha = HomeActivityCoveragePolicyV1.alpha(cell)
    val background = when {
        alpha != null && alpha > 0f -> activityCoverage.copy(alpha = alpha)
        cell.state == HomeActivityCellState.TRACKED -> colors.surfaceContainerHighest
        else -> colors.surface
    }
    val outline = colors.outlineVariant
    val selectedBorder = if (colors.surface.luminance() > 0.5f) Color(0xFF935600) else Color(0xFFFFD54F)
    Box(
        modifier
            .background(background, shape)
            .then(if (cell.state == HomeActivityCellState.BEFORE_TRACKING) {
                Modifier.border(0.5.dp, outline, shape).drawBehind {
                    drawLine(outline, Offset(size.width * 0.3f, size.height * 0.7f),
                        Offset(size.width * 0.7f, size.height * 0.3f), strokeWidth = 1.dp.toPx())
                }
            } else Modifier)
            .then(if (active) Modifier.border(2.5.dp, selectedBorder, shape) else Modifier)
            .clickable(enabled = cell.state == HomeActivityCellState.TRACKED, onClick = onClick)
            .testTag("home-activity-cell-${cell.date}")
            .semantics {
                contentDescription = cell.contentDescription + (if (isToday) ", 오늘" else "") +
                    (if (selected) ", 선택됨" else "")
                if (active) stateDescription = "활성"
                if (cell.state != HomeActivityCellState.TRACKED) disabled()
            }
    ) {
        if (cell.kinds.isNotEmpty()) {
            // Count remains readable without discriminating similar color intensities.
            val ink = if (cell.kinds.size == 1) colors.onSurface else colors.surface
            Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                repeat(cell.kinds.size) { Box(Modifier.size(2.dp).background(ink, RoundedCornerShape(1.dp))) }
            }
        }
        preview?.invoke()
    }
}

@Composable
private fun ActivityDayPreview(
    date: String,
    expectedOwnerId: String,
    previewSheet: HomePreviewSheet?,
    state: HomeActivityDayDetailsUiState,
    preferredMassUnit: MassUnit,
    onDismissRequest: () -> Unit,
    onOpenRecords: () -> Unit
) {
    val details = (state as? HomeActivityDayDetailsUiState.Ready)
        ?.takeIf { it.ownerId == expectedOwnerId && it.details.date == date }
        ?.details
    val isLoading = (state as? HomeActivityDayDetailsUiState.Loading)
        ?.let { it.ownerId == expectedOwnerId && it.date == date } ?: false
    val error = (state as? HomeActivityDayDetailsUiState.Error)
        ?.let { it.ownerId == expectedOwnerId && it.date == date } ?: false
    val rows = remember(details, preferredMassUnit) {
        details?.let { homeActivityPreviewRows(it, preferredMassUnit) }.orEmpty()
    }
    val content: @Composable () -> Unit = {
        ActivityPreviewContent(date, expectedOwnerId, isLoading || details == null && !error,
            error, rows, onDismissRequest, onOpenRecords)
    }
    if (previewSheet != null) {
        previewSheet(onDismissRequest, content)
        return
    }
    val density = LocalDensity.current
    val colors = MaterialTheme.colorScheme
    val positionProvider = remember(density) { ActivityCalloutPositionProvider(density) }
    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = false, dismissOnClickOutside = false)
    ) {
        Column(
            modifier = Modifier.widthIn(max = 240.dp)
                .drawBehind {
                    val tailHeight = 6.dp.toPx()
                    val halfWidth = 7.dp.toPx()
                    val centerX = positionProvider.arrowCenterPx.toFloat()
                        .coerceIn(halfWidth, size.width - halfWidth)
                    val path = Path().apply {
                        moveTo(centerX - halfWidth, size.height - tailHeight)
                        lineTo(centerX, size.height)
                        lineTo(centerX + halfWidth, size.height - tailHeight)
                        close()
                    }
                    drawPath(path, colors.surface)
                }
                .padding(bottom = 6.dp)
                .testTag("home-activity-preview-$date"),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            Column(
                modifier = Modifier.shadow(8.dp, RoundedCornerShape(12.dp))
                    .background(colors.surface, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                content()
            }
        }
    }
}

private class ActivityCalloutPositionProvider(
    private val density: androidx.compose.ui.unit.Density
) : PopupPositionProvider {
    var arrowCenterPx: Int = 0
        private set

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val margin = with(density) { 8.dp.roundToPx() }
        val minX = margin
        val maxX = (windowSize.width - popupContentSize.width - margin).coerceAtLeast(minX)
        val centeredX = anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2
        val x = centeredX.coerceIn(minX, maxX)
        arrowCenterPx = (anchorBounds.center.x - x)
            .coerceIn(with(density) { 14.dp.roundToPx() }, popupContentSize.width - with(density) { 14.dp.roundToPx() })

        val y = (anchorBounds.top - popupContentSize.height).coerceAtLeast(margin)
        return IntOffset(x, y)
    }
}

@Composable
private fun ActivityLegend() {
    Column(Modifier.fillMaxWidth().padding(top = FitnessSpacing.small),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("하루 기록 종류 · 운동 / 식단 / 체중",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth().testTag("home-activity-legend-meaning"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            (0..3).forEach { count ->
                val kinds = HomeActivityCoveragePolicyV1.baselineKinds.take(count).toSet()
                val alpha = HomeActivityCoveragePolicyV1.alpha(kinds)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.size(10.dp).background(
                        if (count == 0) MaterialTheme.colorScheme.surfaceContainerHighest
                        else activityCoverage.copy(alpha = alpha), RoundedCornerShape(2.dp)
                    ))
                    Text("${count}종", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Text(
            "사선: 첫 기록 이전 · 빈 칸: 미래 날짜\n집계는 첫 기록 이후부터 오늘까지의 날짜만 포함해요.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ActivityPreviewContent(
    date: String,
    expectedOwnerId: String,
    loading: Boolean,
    error: Boolean,
    rows: List<HomeActivityPreviewRow>,
    onDismissRequest: () -> Unit,
    onOpenRecords: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                date,
                modifier = Modifier.weight(1f).testTag("home-activity-preview-date")
                    .semantics { contentDescription = date.replace('-', ' ') },
                color = colors.onSurface,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            IconButton(onClick = onDismissRequest,
                modifier = Modifier.size(48.dp).testTag("home-activity-preview-close")) {
                Text("×", style = MaterialTheme.typography.headlineSmall, color = colors.onSurface,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = "기록 요약 닫기" })
            }
        }
        when {
            loading ->
                Text("기록을 불러오는 중", color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
            error -> Text("기록을 불러오지 못했어요", color = colors.onSurface,
                style = MaterialTheme.typography.bodyMedium)
            rows.isEmpty() ->
                Text("기록 없음", modifier = Modifier.testTag("home-activity-preview-empty"),
                    color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
            else -> key(expectedOwnerId, date) {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 180.dp)
                        .background(colors.surfaceContainerLow, RoundedCornerShape(8.dp))
                        .border(1.dp, colors.outlineVariant, RoundedCornerShape(8.dp))
                        .clip(RoundedCornerShape(8.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(8.dp)
                        .testTag("home-activity-preview-scroll"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    rows.forEach { row ->
                        Row(
                            Modifier.testTag("home-activity-preview-${row.kind.name.lowercase()}"),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(row.kind.label, color = colors.onSurface,
                                style = MaterialTheme.typography.bodyMedium)
                            Text("·", color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
                            Text(row.summary, color = colors.onSurface,
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        TextButton(onClick = onOpenRecords,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .testTag("home-activity-open-records")) {
            Text("기록 보기 ›", color = colors.onSurface,
                style = MaterialTheme.typography.labelLarge)
        }
    }
}
