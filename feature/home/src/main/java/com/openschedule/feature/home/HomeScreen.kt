package com.openschedule.feature.home

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openschedule.core.model.AppSettings
import com.openschedule.core.model.Course
import com.openschedule.core.model.CourseSlot
import com.openschedule.core.model.HomeLayout
import com.openschedule.core.model.HomeLayoutReflow
import com.openschedule.core.model.HomeWidgetPlacement
import com.openschedule.core.model.Timetable
import com.openschedule.core.model.WeekMath
import com.openschedule.core.model.normalizedColor
import com.openschedule.core.ui.LiquidGlassSurface
import com.openschedule.core.ui.LocalCourseColors
import com.openschedule.core.ui.LocalFloatingNavSpace
import com.openschedule.core.ui.LocalWallpaperActive
import com.openschedule.core.ui.NavIcons
import com.openschedule.core.ui.ScreenHeader
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class HomeShortcut(
    val id: String,
    val label: String,
    val iconKey: String,
    val installed: Boolean,
)

data class HomeAppEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val iconKey: String,
    val accentHex: Long = 0xFF1F5EFF,
    val isPlugin: Boolean = false,
)

/** A widget supplied by a plugin module. */
class HomeWidgetSpec(
    val id: String,
    val title: String,
    val iconKey: String,
    val available: Boolean,
    val content: @Composable (Modifier) -> Unit,
)

private data class TodayCourse(val course: Course, val slot: CourseSlot)

private data class WidgetMeta(
    val type: String,
    val title: String,
    val iconKey: String,
    val single: Boolean,
    val available: Boolean,
)

private data class WidgetSize(val columns: Int, val rows: Int) {
    val label: String get() = "$columns × $rows"
}

private val SIZE_OPTIONS = listOf(
    WidgetSize(1, 1),
    WidgetSize(2, 1),
    WidgetSize(1, 2),
    WidgetSize(2, 2),
)

private const val TYPE_FOLDER = "folder"
private const val CELL_HEIGHT_DP = 122
private const val COLLISION_DWELL_MS = 220L
private const val EMPTY_CELL_DWELL_MS = 60L
private const val ENTER_EDIT_HOLD_MS = 550L
private const val EDIT_DRAG_HOLD_MS = 280L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    layout: HomeLayout,
    onLayoutChange: (HomeLayout) -> Unit,
    externalWidgets: List<HomeWidgetSpec>,
    shortcuts: List<HomeShortcut>,
    timetableEnabled: Boolean,
    onOpen: (String) -> Unit,
    unreadAnnouncements: Int = 0,
    onOpenAnnouncements: () -> Unit = {},
    homeStyle: String = AppSettings.HOME_STYLE_WIDGETS,
    onHomeStyleChange: (String) -> Unit = {},
    allApps: List<HomeAppEntry> = emptyList(),
    onOpenApp: (String) -> Unit = onOpen,
) {
    val timetable by viewModel.timetable.collectAsStateWithLifecycle()
    val weather by viewModel.weather.collectAsStateWithLifecycle()
    val loadingWeather by viewModel.loadingWeather.collectAsStateWithLifecycle()
    val weatherError by viewModel.weatherError.collectAsStateWithLifecycle()

    val safeLayout = remember(layout) { sanitizeLayout(layout) }
    val today = LocalDate.now()
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalTime.now()
            delay(30_000)
        }
    }
    val week = WeekMath.currentWeek(
        today = today,
        semesterStart = WeekMath.parseDate(timetable.semesterStart),
        totalWeeks = timetable.totalWeeks,
    )
    val allTodayCourses = if (timetableEnabled) {
        timetable.courses
            .flatMap { course ->
                course.slotsOn(today.dayOfWeek.value, week).map { slot ->
                    TodayCourse(course, slot)
                }
            }
            .sortedBy { it.slot.startPeriod }
    } else {
        emptyList()
    }
    val todayCourses = allTodayCourses.filter { occurrence ->
        val end = timetable.period(occurrence.slot.endPeriod)?.end
        val endTime = end?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
        endTime == null || endTime.isAfter(now)
    }
    val todayFinished = allTodayCourses.isNotEmpty() && todayCourses.isEmpty()

    var editMode by remember { mutableStateOf(false) }
    var isDraggingWidget by remember { mutableStateOf(false) }
    var showStylePicker by remember { mutableStateOf(false) }
    var showWeather by remember { mutableStateOf(false) }
    var pickerCell by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var sizingId by remember { mutableStateOf<String?>(null) }
    var sizeError by remember { mutableStateOf<String?>(null) }
    var folderConfigId by remember { mutableStateOf<String?>(null) }
    var openFolderId by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val effectiveApps = remember(allApps, shortcuts) {
        if (allApps.isNotEmpty()) {
            allApps
        } else {
            shortcuts.filter { it.installed }.map {
                HomeAppEntry(
                    id = it.id,
                    title = it.label,
                    subtitle = "常用功能",
                    iconKey = it.iconKey,
                )
            }
        }
    }

    if (showWeather) {
        WeatherScreen(
            viewModel = viewModel,
            onBack = { showWeather = false },
        )
        return
    }

    val meta = buildMeta(externalWidgets)
    val installedShortcuts = shortcuts.filter { it.installed }

    fun persist(next: HomeLayout) {
        onLayoutChange(sanitizeLayout(next))
    }

    fun showMessage(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    fun addWidget(type: String, row: Int, col: Int) {
        val info = meta.firstOrNull { it.type == type } ?: return
        if (info.single && safeLayout.widgets.any { it.type == type }) return
        val placement = if (type == TYPE_FOLDER) {
            HomeWidgetPlacement(
                id = "folder-${UUID.randomUUID()}",
                type = type,
                row = row,
                col = col,
                title = "文件夹",
                shortcuts = installedShortcuts.map { it.id },
            )
        } else {
            HomeWidgetPlacement(id = type, type = type, row = row, col = col)
        }
        if (overlaps(safeLayout.widgets, null, row, col, 1, 1)) {
            showMessage("这里放不下")
            return
        }
        persist(safeLayout.copy(widgets = safeLayout.widgets + placement))
    }

    fun resizeWidget(id: String, size: WidgetSize) {
        val result = placeWithSize(safeLayout, id, size)
        if (result == null) {
            sizeError = "没有足够的空位"
            return
        }
        persist(result)
        sizingId = null
        sizeError = null
    }

    fun updateWidget(updated: HomeWidgetPlacement) {
        persist(
            safeLayout.copy(
                widgets = safeLayout.widgets.map {
                    if (it.id == updated.id) updated else it
                },
            ),
        )
    }

    fun addRow() {
        if (safeLayout.rows >= HomeLayout.MAX_ROWS) return
        persist(safeLayout.copy(rows = safeLayout.rows + 1))
    }

    fun removeLastRow() {
        val rows = safeLayout.rows
        if (rows <= HomeLayout.MIN_ROWS) return
        val lastRowOccupied = safeLayout.widgets.any { widget ->
            widget.row + widget.rowSpan > rows - 1
        }
        if (lastRowOccupied) {
            showMessage("最后一行还有组件")
            return
        }
        persist(safeLayout.copy(rows = rows - 1))
    }

    val pickerOptions = meta.filter { option ->
        option.available &&
            (!option.single || safeLayout.widgets.none { it.type == option.type })
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            ScreenHeader(title = if (editMode) "编辑主页" else "主页") {
                if (editMode) {
                    TextButton(onClick = { editMode = false }) { Text("完成") }
                } else {
                    if (unreadAnnouncements > 0) {
                        IconButton(onClick = onOpenAnnouncements) {
                            Box {
                                Icon(
                                    Icons.Filled.Campaign,
                                    contentDescription = "查看公告，$unreadAnnouncements 条未读",
                                    modifier = Modifier.size(24.dp),
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 4.dp, y = (-2).dp)
                                        .size(8.dp)
                                        .background(MaterialTheme.colorScheme.error, CircleShape)
                                        .border(
                                            1.dp,
                                            MaterialTheme.colorScheme.surface,
                                            CircleShape,
                                        ),
                                )
                            }
                        }
                    }
                    IconButton(onClick = {
                        editMode = false
                        showStylePicker = true
                    }) {
                        Icon(Icons.Filled.DashboardCustomize, contentDescription = "切换主页样式")
                    }
                    if (homeStyle == AppSettings.HOME_STYLE_WIDGETS) {
                        IconButton(onClick = { editMode = true }) {
                            Icon(Icons.Filled.Edit, contentDescription = "编辑主页")
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState(), enabled = !isDraggingWidget)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = LocalFloatingNavSpace.current + 24.dp),
            ) {
                Text(
                    text = buildString {
                        append("${today.monthValue} 月 ${today.dayOfMonth} 日 ")
                        append(WeekMath.dayLabel(today.dayOfWeek.value))
                        if (timetableEnabled) append(" · 第 $week 周")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                )
                Spacer(Modifier.height(10.dp))

                when (homeStyle) {
                    AppSettings.HOME_STYLE_LAUNCHER -> {
                        HomeLauncherMode(
                            week = week,
                            timetableEnabled = timetableEnabled,
                            todayCourses = todayCourses,
                            todayFinished = todayFinished,
                            timetable = timetable,
                            weather = weather,
                            loadingWeather = loadingWeather,
                            apps = effectiveApps,
                            onOpenWeather = { showWeather = true },
                            onOpenApp = onOpenApp,
                        )
                    }

                    AppSettings.HOME_STYLE_DIAL -> {
                        HomeRadialDialMode(
                            week = week,
                            timetableEnabled = timetableEnabled,
                            todayCourses = todayCourses,
                            todayFinished = todayFinished,
                            timetable = timetable,
                            weather = weather,
                            apps = effectiveApps,
                            onOpenWeather = { showWeather = true },
                            onOpenApp = onOpenApp,
                        )
                    }

                    AppSettings.HOME_STYLE_COMPACT -> {
                        HomeCompactListMode(
                            todayCourses = todayCourses,
                            todayFinished = todayFinished,
                            timetable = timetable,
                            timetableEnabled = timetableEnabled,
                            weather = weather,
                            apps = effectiveApps,
                            onOpenWeather = { showWeather = true },
                            onOpenApp = onOpenApp,
                        )
                    }

                    else -> {
                        HomeCanvas(
                            layout = safeLayout,
                            editMode = editMode,
                            onEnterEditMode = { editMode = true },
                            meta = meta,
                            externalWidgets = externalWidgets,
                            shortcuts = installedShortcuts,
                            timetable = timetable,
                            timetableEnabled = timetableEnabled,
                            todayCourses = todayCourses,
                            todayFinished = todayFinished,
                            weather = weather,
                            loadingWeather = loadingWeather,
                            onOpen = onOpen,
                            onOpenWeather = { showWeather = true },
                            onPickCell = { row, col -> pickerCell = row to col },
                            onRequestSize = {
                                sizingId = it
                                sizeError = null
                            },
                            onRequestFolderConfig = { folderConfigId = it },
                            onOpenFolder = { openFolderId = it },
                            onCommitLayout = { nextLayout -> persist(nextLayout) },
                            onBlockedMove = { showMessage("目标位置放不下") },
                            onRemove = { id ->
                                persist(safeLayout.copy(widgets = safeLayout.widgets.filterNot { it.id == id }))
                            },
                            onDragActiveChange = { active -> isDraggingWidget = active },
                        )

                        if (editMode) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                TextButton(
                                    onClick = ::addRow,
                                    enabled = safeLayout.rows < HomeLayout.MAX_ROWS,
                                ) { Text("添加一行") }
                                TextButton(
                                    onClick = ::removeLastRow,
                                    enabled = safeLayout.rows > HomeLayout.MIN_ROWS,
                                    modifier = Modifier.weight(1f),
                                ) { Text("删除空行") }
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = LocalFloatingNavSpace.current + 16.dp),
        )
    }

    pickerCell?.let { (row, col) ->
        WidgetPickerSheet(
            options = pickerOptions,
            onPick = { type ->
                addWidget(type, row, col)
                pickerCell = null
            },
            onDismiss = { pickerCell = null },
        )
    }

    sizingId?.let { id ->
        val widget = safeLayout.widgets.firstOrNull { it.id == id }
        if (widget != null) {
            SizeDialog(
                current = WidgetSize(widget.colSpan, widget.rowSpan),
                error = sizeError,
                onPick = { size -> resizeWidget(id, size) },
                onDismiss = {
                    sizingId = null
                    sizeError = null
                },
            )
        } else {
            LaunchedEffect(id) { sizingId = null }
        }
    }

    folderConfigId?.let { id ->
        val folder = safeLayout.widgets.firstOrNull { it.id == id }
        if (folder != null) {
            FolderConfigSheet(
                placement = folder,
                shortcuts = installedShortcuts,
                onSave = { title, selected ->
                    updateWidget(
                        folder.copy(
                            title = title,
                            shortcuts = selected,
                        ),
                    )
                    folderConfigId = null
                },
                onDismiss = { folderConfigId = null },
            )
        } else {
            LaunchedEffect(id) { folderConfigId = null }
        }
    }

    if (showStylePicker) {
        HomeStylePickerSheet(
            currentStyle = homeStyle,
            onPick = { style ->
                onHomeStyleChange(style)
                showStylePicker = false
            },
            onDismiss = { showStylePicker = false },
        )
    }

    openFolderId?.let { id ->
        val folder = safeLayout.widgets.firstOrNull { it.id == id }
        if (folder != null) {
            FolderSheet(
                title = folder.title.ifBlank { "文件夹" },
                entries = folderEntries(folder, installedShortcuts),
                onOpen = { shortcutId ->
                    openFolderId = null
                    onOpen(shortcutId)
                },
                onDismiss = { openFolderId = null },
            )
        } else {
            LaunchedEffect(id) { openFolderId = null }
        }
    }
}

@Composable
private fun HomeCanvas(
    layout: HomeLayout,
    editMode: Boolean,
    onEnterEditMode: () -> Unit,
    meta: List<WidgetMeta>,
    externalWidgets: List<HomeWidgetSpec>,
    shortcuts: List<HomeShortcut>,
    timetable: Timetable,
    timetableEnabled: Boolean,
    todayCourses: List<TodayCourse>,
    todayFinished: Boolean,
    weather: WeatherUi?,
    loadingWeather: Boolean,
    onOpen: (String) -> Unit,
    onOpenWeather: () -> Unit,
    onPickCell: (Int, Int) -> Unit,
    onRequestSize: (String) -> Unit,
    onRequestFolderConfig: (String) -> Unit,
    onOpenFolder: (String) -> Unit,
    onCommitLayout: (HomeLayout) -> Unit,
    onBlockedMove: () -> Unit,
    onRemove: (String) -> Unit,
    onDragActiveChange: (Boolean) -> Unit = {},
) {
    val hasWallpaper = LocalWallpaperActive.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current
    val coroutineScope = rememberCoroutineScope()
    val latestLayout by rememberUpdatedState(layout)

    var dragId by remember { mutableStateOf<String?>(null) }
    var dragBaseLayout by remember { mutableStateOf<HomeLayout?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var candidateTarget by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var committedPreviewTarget by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var previewResult by remember { mutableStateOf<HomeLayoutReflow.Result?>(null) }
    var previewBlocked by remember { mutableStateOf(false) }
    var dragSize by remember { mutableStateOf(WidgetSize(1, 1)) }
    var dragStart by remember { mutableStateOf<Pair<Int, Int>>(0 to 0) }
    var collisionPulseSeq by remember { mutableIntStateOf(0) }

    var settlingId by remember { mutableStateOf<String?>(null) }
    val settlingOffset = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val dragCollisionPulse = remember { Animatable(1f) }

    LaunchedEffect(collisionPulseSeq) {
        if (collisionPulseSeq > 0 && dragId != null) {
            dragCollisionPulse.snapTo(1.038f)
            dragCollisionPulse.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.56f,
                    stiffness = Spring.StiffnessMedium,
                ),
            )
        }
    }

    // Damped collision reflow: wait briefly when hovering over another widget
    // before squeezing it downward so passing over cards doesn't feel twitchy.
    LaunchedEffect(dragId, candidateTarget) {
        val activeId = dragId ?: return@LaunchedEffect
        val base = dragBaseLayout ?: return@LaunchedEffect
        val target = candidateTarget ?: return@LaunchedEffect

        val collides = HomeLayoutReflow.collidesWithOthers(
            baseLayout = base,
            draggedId = activeId,
            targetRow = target.first,
            targetCol = target.second,
        )
        delay(if (collides) COLLISION_DWELL_MS else EMPTY_CELL_DWELL_MS)

        val reflow = HomeLayoutReflow.reflowWithPushDown(
            baseLayout = base,
            draggedId = activeId,
            targetRow = target.first,
            targetCol = target.second,
        )
        val previousDisplaced = previewResult?.displacedIds ?: emptySet()
        val previousTarget = committedPreviewTarget

        committedPreviewTarget = target
        if (reflow == null) {
            previewBlocked = true
            previewResult = null
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        } else {
            previewBlocked = false
            previewResult = reflow
            if (reflow.displacedIds.isNotEmpty() &&
                (reflow.displacedIds != previousDisplaced || target != previousTarget)
            ) {
                collisionPulseSeq++
                if (!view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            } else if (target != previousTarget) {
                if (!view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
        }
    }

    val activeLayout = previewResult?.layout ?: layout
    val displacedIds = previewResult?.displacedIds ?: emptySet()
    val rows = activeLayout.rows

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val gap = 10.dp
        val cellWidth = (maxWidth - gap) / 2
        val cellHeight = CELL_HEIGHT_DP.dp
        val stepX = with(density) { (cellWidth + gap).toPx() }
        val stepY = with(density) { (cellHeight + gap).toPx() }
        val gridHeight by animateDpAsState(
            targetValue = cellHeight * rows + gap * (rows - 1),
            animationSpec = spring(
                dampingRatio = 0.86f,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "homeGridHeight",
        )
        val occupied = activeLayout.widgets.flatMap { it.cells() }.toSet()

        fun beginDrag(widgetId: String) {
            val base = latestLayout
            val current = base.widgets.firstOrNull { it.id == widgetId } ?: return
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            settlingId = null
            dragId = widgetId
            dragBaseLayout = base
            dragStart = current.row to current.col
            dragSize = WidgetSize(current.colSpan, current.rowSpan)
            dragOffset = Offset.Zero
            candidateTarget = current.row to current.col
            committedPreviewTarget = current.row to current.col
            previewResult = null
            previewBlocked = false
            onDragActiveChange(true)
        }

        fun updateDrag(amount: Offset) {
            val base = dragBaseLayout ?: return
            dragOffset += amount
            val maxRow = (base.rows - dragSize.rows).coerceAtLeast(0)
            val maxCol = (HomeLayout.COLUMNS - dragSize.columns).coerceAtLeast(0)
            val current = candidateTarget ?: dragStart
            val floatRow = dragStart.first + dragOffset.y / stepY
            val floatCol = dragStart.second + dragOffset.x / stepX
            val nextRow = HomeLayoutReflow.resolveHysteresisAxis(
                floatPos = floatRow,
                currentCell = current.first,
                minCell = 0,
                maxCell = maxRow,
            )
            val nextCol = HomeLayoutReflow.resolveHysteresisAxis(
                floatPos = floatCol,
                currentCell = current.second,
                minCell = 0,
                maxCell = maxCol,
            )
            val nextCell = nextRow to nextCol
            if (nextCell != candidateTarget) {
                candidateTarget = nextCell
            }
        }

        fun settleAndResetDrag(id: String?, start: Pair<Int, Int>, finalTarget: Pair<Int, Int>, offsetAtRelease: Offset) {
            if (id != null) {
                val releasePx = Offset(
                    x = start.second * stepX + offsetAtRelease.x,
                    y = start.first * stepY + offsetAtRelease.y,
                )
                val snappedPx = Offset(
                    x = finalTarget.second * stepX,
                    y = finalTarget.first * stepY,
                )
                val delta = releasePx - snappedPx
                if (delta.getDistanceSquared() > 1f) {
                    settlingId = id
                    coroutineScope.launch {
                        settlingOffset.snapTo(delta)
                        settlingOffset.animateTo(
                            targetValue = Offset.Zero,
                            animationSpec = spring(
                                dampingRatio = 0.80f,
                                stiffness = Spring.StiffnessMedium,
                            ),
                        )
                        if (settlingId == id) settlingId = null
                    }
                }
            }
            dragId = null
            dragBaseLayout = null
            candidateTarget = null
            committedPreviewTarget = null
            previewResult = null
            previewBlocked = false
            dragOffset = Offset.Zero
            onDragActiveChange(false)
        }

        fun endDrag() {
            val id = dragId
            val base = dragBaseLayout
            val target = candidateTarget
            val start = dragStart
            val offsetAtRelease = dragOffset
            val alreadyCommitted = previewResult != null && committedPreviewTarget == target

            var finalTarget = start
            if (id != null && base != null && target != null && target != start) {
                val resolved = if (alreadyCommitted) {
                    previewResult
                } else {
                    HomeLayoutReflow.reflowWithPushDown(base, id, target.first, target.second)
                }
                if (resolved == null) {
                    onBlockedMove()
                } else {
                    if (!alreadyCommitted && resolved.displacedIds.isNotEmpty()) {
                        if (!view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    }
                    finalTarget = target
                    onCommitLayout(resolved.layout)
                }
            }
            settleAndResetDrag(id, start, finalTarget, offsetAtRelease)
        }

        fun cancelDrag() {
            settleAndResetDrag(dragId, dragStart, dragStart, dragOffset)
        }

        val latestEditMode by rememberUpdatedState(editMode)
        val latestOnEnterEditMode by rememberUpdatedState(onEnterEditMode)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(gridHeight)
                .pointerInput(editMode) {
                    if (editMode) return@pointerInput
                    detectHoldOnly(holdDurationMs = ENTER_EDIT_HOLD_MS) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        latestOnEnterEditMode()
                    }
                },
        ) {
            if (editMode) {
                val emptyAlpha = if (dragId != null) 0.28f else 1f
                for (row in 0 until rows) {
                    for (col in 0 until HomeLayout.COLUMNS) {
                        if ((row to col) in occupied) continue
                        Box(
                            modifier = Modifier
                                .offset(x = (cellWidth + gap) * col, y = (cellHeight + gap) * row)
                                .width(cellWidth)
                                .height(cellHeight)
                                .alpha(emptyAlpha)
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(18.dp),
                                )
                                .clickable(enabled = dragId == null) { onPickCell(row, col) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Add,
                                contentDescription = "添加组件",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (dragId != null && candidateTarget != null) {
                val target = candidateTarget!!
                val slotX by animateDpAsState(
                    targetValue = (cellWidth + gap) * target.second,
                    animationSpec = spring(
                        dampingRatio = 0.85f,
                        stiffness = Spring.StiffnessMedium,
                    ),
                    label = "dropSlotX",
                )
                val slotY by animateDpAsState(
                    targetValue = (cellHeight + gap) * target.first,
                    animationSpec = spring(
                        dampingRatio = 0.85f,
                        stiffness = Spring.StiffnessMedium,
                    ),
                    label = "dropSlotY",
                )
                val isConfirmed = committedPreviewTarget == target
                val borderColor = when {
                    previewBlocked -> MaterialTheme.colorScheme.error
                    isConfirmed -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                }
                val fillColor = when {
                    previewBlocked -> MaterialTheme.colorScheme.error.copy(alpha = 0.10f)
                    isConfirmed -> MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                    else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.04f)
                }
                Box(
                    modifier = Modifier
                        .offset(x = slotX, y = slotY)
                        .width(cellWidth * dragSize.columns + gap * (dragSize.columns - 1))
                        .height(cellHeight * dragSize.rows + gap * (dragSize.rows - 1))
                        .zIndex(1f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(fillColor)
                        .border(
                            width = if (isConfirmed || previewBlocked) 2.dp else 1.5.dp,
                            color = borderColor,
                            shape = RoundedCornerShape(20.dp),
                        ),
                )
            }

            activeLayout.widgets.forEach { widget ->
                key(widget.id) {
                    val info = meta.firstOrNull { it.type == widget.type }
                    val available = info?.available == true
                    val dragging = dragId == widget.id
                    val settling = settlingId == widget.id
                    val displaced = !dragging && widget.id in displacedIds

                    val anchorX = if (dragging) {
                        (cellWidth + gap) * dragStart.second
                    } else {
                        (cellWidth + gap) * widget.col
                    }
                    val anchorY = if (dragging) {
                        (cellHeight + gap) * dragStart.first
                    } else {
                        (cellHeight + gap) * widget.row
                    }
                    val animX = remember { Animatable(anchorX, Dp.VectorConverter) }
                    val animY = remember { Animatable(anchorY, Dp.VectorConverter) }
                    LaunchedEffect(anchorX, anchorY, dragging, settling) {
                        if (dragging || settling) {
                            animX.snapTo(anchorX)
                            animY.snapTo(anchorY)
                        } else {
                            launch {
                                animX.animateTo(
                                    targetValue = anchorX,
                                    animationSpec = spring(
                                        dampingRatio = 0.78f,
                                        stiffness = Spring.StiffnessMediumLow,
                                    ),
                                )
                            }
                            launch {
                                animY.animateTo(
                                    targetValue = anchorY,
                                    animationSpec = spring(
                                        dampingRatio = 0.78f,
                                        stiffness = Spring.StiffnessMediumLow,
                                    ),
                                )
                            }
                        }
                    }

                    val bumpScale = remember { Animatable(1f) }
                    LaunchedEffect(widget.row, widget.col, displaced) {
                        if (displaced) {
                            bumpScale.snapTo(0.955f)
                            bumpScale.animateTo(
                                targetValue = 1f,
                                animationSpec = spring(
                                    dampingRatio = 0.56f,
                                    stiffness = Spring.StiffnessMedium,
                                ),
                            )
                        }
                    }
                    val displacedBorderAlpha by animateFloatAsState(
                        targetValue = if (displaced) 0.52f else 0f,
                        animationSpec = tween(durationMillis = 180),
                        label = "displacedBorderAlpha",
                    )

                    val w = cellWidth * widget.colSpan + gap * (widget.colSpan - 1)
                    val h = cellHeight * widget.rowSpan + gap * (widget.rowSpan - 1)
                    val dragScale by animateFloatAsState(
                        targetValue = if (dragging) 1.04f else 1f,
                        animationSpec = spring(stiffness = Spring.StiffnessMedium),
                        label = "widgetDragScale",
                    )
                    val finalScale = if (dragging) {
                        dragScale * dragCollisionPulse.value
                    } else {
                        bumpScale.value
                    }
                    val jiggleTransition = rememberInfiniteTransition(label = "widgetJiggle")
                    val jiggleAngle by jiggleTransition.animateFloat(
                        initialValue = -0.85f,
                        targetValue = 0.85f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(durationMillis = 135, easing = LinearEasing),
                            repeatMode = RepeatMode.Reverse,
                            initialStartOffset = StartOffset((widget.id.hashCode() and 0x7FFFFFFF) % 130),
                        ),
                        label = "jiggleAngle",
                    )
                    val activeRotation = if (editMode && !dragging && !settling) jiggleAngle else 0f
                    val activeTx = when {
                        dragging -> dragOffset.x
                        settling -> settlingOffset.value.x
                        else -> 0f
                    }
                    val activeTy = when {
                        dragging -> dragOffset.y
                        settling -> settlingOffset.value.y
                        else -> 0f
                    }

                    Box(
                        modifier = Modifier
                            .offset(
                                x = if (dragging || settling) anchorX else animX.value,
                                y = if (dragging || settling) anchorY else animY.value,
                            )
                            .width(w)
                            .height(h)
                            .zIndex(
                                when {
                                    dragging -> 10f
                                    settling -> 6f
                                    displaced -> 3f
                                    else -> 2f
                                },
                            )
                            .graphicsLayer {
                                translationX = activeTx
                                translationY = activeTy
                                scaleX = finalScale
                                scaleY = finalScale
                                rotationZ = activeRotation
                            },
                    ) {
                        if (available) {
                            LiquidGlassSurface(
                                cornerRadius = 20.dp,
                                alpha = if (hasWallpaper) 0.92f else 1.0f,
                                shadowElevation = if (dragging) 14.dp else if (hasWallpaper) 5.dp else 2.dp,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .alpha(if (dragging) 0.94f else 1f)
                                    .then(
                                        if (displacedBorderAlpha > 0.01f) {
                                            Modifier.border(
                                                width = 1.5.dp,
                                                color = MaterialTheme.colorScheme.primary.copy(
                                                    alpha = displacedBorderAlpha,
                                                ),
                                                shape = RoundedCornerShape(20.dp),
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .pointerInput(widget.id, stepX, stepY) {
                                        detectHoldThenDrag(
                                            holdDurationMs = {
                                                if (latestEditMode) EDIT_DRAG_HOLD_MS else ENTER_EDIT_HOLD_MS
                                            },
                                            onHoldStart = {
                                                if (!latestEditMode) latestOnEnterEditMode()
                                                beginDrag(widget.id)
                                            },
                                            onDrag = { delta -> updateDrag(delta) },
                                            onDragEnd = { endDrag() },
                                            onDragCancel = { cancelDrag() },
                                        )
                                    },
                            ) {
                                val fontScale = when {
                                    widget.colSpan == 2 && widget.rowSpan == 2 -> 1.10f
                                    widget.rowSpan == 2 -> 1.06f
                                    widget.colSpan == 2 -> 1.03f
                                    else -> 1f
                                }
                                val widgetDensity = remember(
                                    density.density,
                                    density.fontScale,
                                    fontScale,
                                ) {
                                    Density(density.density, density.fontScale * fontScale)
                                }
                                CompositionLocalProvider(LocalDensity provides widgetDensity) {
                                    WidgetContent(
                                        widget = widget,
                                        modifier = Modifier.fillMaxSize(),
                                        externalWidgets = externalWidgets,
                                        shortcuts = shortcuts,
                                        timetable = timetable,
                                        timetableEnabled = timetableEnabled,
                                        todayCourses = todayCourses,
                                        todayFinished = todayFinished,
                                        weather = weather,
                                        loadingWeather = loadingWeather,
                                        onOpen = { targetId -> if (!editMode) onOpen(targetId) },
                                        onOpenWeather = { if (!editMode) onOpenWeather() },
                                        onOpenFolder = { if (!editMode) onOpenFolder(widget.id) },
                                    )
                                }
                            }

                            if (editMode) {
                                WidgetEditControls(
                                    isFolder = widget.type == TYPE_FOLDER,
                                    onRemove = { onRemove(widget.id) },
                                    onResize = { onRequestSize(widget.id) },
                                    onConfigure = { onRequestFolderConfig(widget.id) },
                                )
                            }
                        } else if (editMode) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(18.dp),
                                    ),
                            ) {
                                Column(
                                    modifier = Modifier.align(Alignment.Center),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        text = info?.title ?: widget.type,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        text = "插件未安装",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                WidgetRemoveButton(
                                    onClick = { onRemove(widget.id) },
                                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetContent(
    widget: HomeWidgetPlacement,
    modifier: Modifier,
    externalWidgets: List<HomeWidgetSpec>,
    shortcuts: List<HomeShortcut>,
    timetable: Timetable,
    timetableEnabled: Boolean,
    todayCourses: List<TodayCourse>,
    todayFinished: Boolean,
    weather: WeatherUi?,
    loadingWeather: Boolean,
    onOpen: (String) -> Unit,
    onOpenWeather: () -> Unit,
    onOpenFolder: () -> Unit,
) {
    when (widget.type) {
        "weather" -> WeatherWidget(
            weather = weather,
            loading = loadingWeather,
            colSpan = widget.colSpan,
            rowSpan = widget.rowSpan,
            onClick = onOpenWeather,
            modifier = modifier,
        )

        "today" -> TodayWidget(
            timetable = timetable,
            timetableEnabled = timetableEnabled,
            courses = todayCourses,
            finished = todayFinished,
            colSpan = widget.colSpan,
            rowSpan = widget.rowSpan,
            onClick = { onOpen(if (timetableEnabled) "timetable" else "plugins") },
            modifier = modifier,
        )

        "date" -> DateWidget(
            timetable = timetable,
            timetableEnabled = timetableEnabled,
            onClick = { onOpen(if (timetableEnabled) "timetable" else "plugins") },
            modifier = modifier,
        )

        TYPE_FOLDER -> FolderWidget(
            placement = widget,
            shortcuts = folderEntries(widget, shortcuts),
            onClick = onOpen,
            onOpenFolder = onOpenFolder,
            modifier = modifier,
        )

        else -> {
            val spec = externalWidgets.firstOrNull { it.id == widget.type && it.available }
            if (spec != null) spec.content(modifier)
        }
    }
}

@Composable
private fun WeatherWidget(
    weather: WeatherUi?,
    loading: Boolean,
    colSpan: Int,
    rowSpan: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val wide = colSpan == 2
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                NavIcons.icon("sun"),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = weather?.city ?: "武汉",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(start = 5.dp),
            )
        }
        if (wide) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = weather?.let { "${it.temperature}°" } ?: if (loading) "…" else "--",
                        fontSize = if (rowSpan == 2) 48.sp else 30.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = weather?.condition ?: if (loading) "获取天气" else "点击查看天气",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                if (weather != null) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "最高 ${weather.high}°",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = "最低 ${weather.low}°",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        if (rowSpan == 2) {
                            Text(
                                text = weather.humidity?.let { "湿度 $it%" }.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            )
                        }
                    }
                } else if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
            if (weather != null) {
                Text(
                    text = "${weather.temperature}°",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = "${weather.condition} · ${weather.high}°/${weather.low}°",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Text(
                    text = if (loading) "获取天气" else "点击查看天气",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
            }
        }
    }
}

@Composable
private fun TodayWidget(
    timetable: Timetable,
    timetableEnabled: Boolean,
    courses: List<TodayCourse>,
    finished: Boolean,
    colSpan: Int,
    rowSpan: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val expanded = colSpan == 2 || rowSpan == 2
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                NavIcons.icon("calendar"),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "今日课程",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(start = 5.dp),
            )
        }
        if (!timetableEnabled) {
            Spacer(Modifier.weight(1f))
            Text("课程表未添加", style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "点击去插件",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (courses.isEmpty()) {
            Spacer(Modifier.weight(1f))
            Text(
                text = if (finished) "今天的课已结束" else "今天没有课",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = "查看课表",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (!expanded) {
            Spacer(Modifier.weight(1f))
            Text(
                text = "${courses.size} 节剩余",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            val next = courses.first()
            Row(
                modifier = Modifier.padding(top = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CourseTimes(timetable, next.slot)
                Text(
                    text = next.course.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 7.dp),
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val visible = if (rowSpan == 2) courses.take(4) else courses.take(2)
                val palette = LocalCourseColors.current
                visible.forEach { occurrence ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CourseTimes(timetable, occurrence.slot)
                        Surface(
                            color = occurrence.course.customColor
                                ?.let { Color(it.toInt()) }
                                ?: palette[normalizedColor(occurrence.course.color)].container,
                            modifier = Modifier
                                .padding(start = 5.dp)
                                .width(3.dp)
                                .height(28.dp),
                        ) {}
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 7.dp),
                        ) {
                            Text(
                                text = occurrence.course.name,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = occurrence.course.location,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (courses.size > visible.size) {
                    Text(
                        text = "还有 ${courses.size - visible.size} 节",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 51.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CourseTimes(
    timetable: Timetable,
    slot: CourseSlot,
    modifier: Modifier = Modifier,
) {
    val start = timetable.period(slot.startPeriod)?.start.orEmpty()
    val end = timetable.period(slot.endPeriod)?.end.orEmpty()
    Column(
        modifier = modifier.width(44.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Text(
            text = start.ifBlank { "--" },
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
        )
        if (end.isNotBlank()) {
            Text(
                text = end,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            )
        }
    }
}

@Composable
private fun DateWidget(
    timetable: Timetable,
    timetableEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val today = LocalDate.now()
    val week = WeekMath.currentWeek(
        today = today,
        semesterStart = WeekMath.parseDate(timetable.semesterStart),
        totalWeeks = timetable.totalWeeks,
    )
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                NavIcons.icon("date"),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "日期",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(start = 5.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            text = today.dayOfMonth.toString(),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = buildString {
                append("${today.monthValue} 月 ${WeekMath.dayLabel(today.dayOfWeek.value)}")
                if (timetableEnabled) append(" · 第 $week 周")
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FolderWidget(
    placement: HomeWidgetPlacement,
    shortcuts: List<HomeShortcut>,
    onClick: (String) -> Unit,
    onOpenFolder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val columns = if (placement.colSpan == 2) 3 else 2
    val visibleRows = if (placement.rowSpan == 2) 3 else 2
    val capacity = columns * visibleRows
    val visible = shortcuts.take(capacity)
    val hasMore = shortcuts.size > capacity

    Column(
        modifier = modifier.padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenFolder),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = placement.title.ifBlank { "文件夹" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (hasMore) {
                Text(
                    text = "+${shortcuts.size - capacity}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (visible.isEmpty()) {
            Text(
                text = "空文件夹",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 6.dp),
            )
            return@Column
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            visible.chunked(columns).forEach { row ->
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    row.forEach { shortcut ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onClick(shortcut.id) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                NavIcons.icon(shortcut.iconKey),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = shortcut.label,
                                fontSize = 8.sp,
                                lineHeight = 9.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    repeat(columns - row.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetEditControls(
    isFolder: Boolean,
    onRemove: () -> Unit,
    onResize: () -> Unit,
    onConfigure: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        if (isFolder) {
            SmallCircleIcon(
                icon = Icons.Filled.Settings,
                contentDescription = "文件夹设置",
                onClick = onConfigure,
                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp),
            )
        }
        SmallCircleIcon(
            icon = Icons.Filled.OpenInFull,
            contentDescription = "调整大小",
            onClick = onResize,
            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp),
        )
        SmallCircleIcon(
            icon = Icons.Filled.Close,
            contentDescription = "移除组件",
            onClick = onRemove,
            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
        )
    }
}

@Composable
private fun WidgetRemoveButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    SmallCircleIcon(
        icon = Icons.Filled.Close,
        contentDescription = "移除组件",
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun SmallCircleIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.95f),
        modifier = modifier
            .size(24.dp)
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WidgetPickerSheet(
    options: List<WidgetMeta>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = "添加组件",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            if (options.isEmpty()) {
                Text(
                    text = "没有可添加的组件",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
            options.forEachIndexed { index, option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(option.type) }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Box(
                            modifier = Modifier.size(36.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                NavIcons.icon(option.iconKey),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Text(
                        text = option.title,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 12.dp),
                    )
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (index != options.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@Composable
private fun SizeDialog(
    current: WidgetSize,
    error: String?,
    onPick: (WidgetSize) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("组件大小") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (error != null) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                SIZE_OPTIONS.forEach { size ->
                    val selected = size == current
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(size) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${size.label} 格",
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = when {
                                    size.columns == 1 && size.rows == 1 -> "一格"
                                    size.columns == 2 && size.rows == 1 -> "横向两格"
                                    size.columns == 1 && size.rows == 2 -> "竖向两格"
                                    else -> "四格"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderConfigSheet(
    placement: HomeWidgetPlacement,
    shortcuts: List<HomeShortcut>,
    onSave: (String, List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember(placement.id) {
        mutableStateOf(placement.title.ifBlank { "文件夹" })
    }
    var selected by remember(placement.id) {
        mutableStateOf(placement.shortcuts.toSet())
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = "文件夹设置",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(8) },
                label = { Text("名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "包含的功能",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
            )
            shortcuts.forEachIndexed { index, shortcut ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            selected = if (shortcut.id in selected) {
                                selected - shortcut.id
                            } else {
                                selected + shortcut.id
                            }
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        NavIcons.icon(shortcut.iconKey),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = shortcut.label,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 10.dp),
                    )
                    Checkbox(
                        checked = shortcut.id in selected,
                        onCheckedChange = {
                            selected = if (it) selected + shortcut.id else selected - shortcut.id
                        },
                    )
                }
                if (index != shortcuts.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            Button(
                onClick = {
                    onSave(
                        title.trim().ifBlank { "文件夹" },
                        shortcuts.filter { it.id in selected }.map { it.id },
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
                    .height(50.dp),
            ) { Text("保存") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderSheet(
    title: String,
    entries: List<HomeShortcut>,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            if (entries.isEmpty()) {
                Text(
                    text = "空文件夹，编辑主页时点齿轮添加功能",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
            entries.forEachIndexed { index, shortcut ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(shortcut.id) }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        NavIcons.icon(shortcut.iconKey),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = shortcut.label,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 12.dp),
                    )
                }
                if (index != entries.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

private fun buildMeta(externalWidgets: List<HomeWidgetSpec>): List<WidgetMeta> {
    val internal = listOf(
        WidgetMeta("weather", "天气", "sun", single = true, available = true),
        WidgetMeta("today", "今日课程", "calendar", single = true, available = true),
        WidgetMeta("date", "日期", "date", single = true, available = true),
        WidgetMeta(TYPE_FOLDER, "文件夹", "widgets", single = false, available = true),
    )
    val external = externalWidgets.map {
        WidgetMeta(it.id, it.title, it.iconKey, single = true, available = it.available)
    }
    return internal + external
}

private fun sanitizeLayout(layout: HomeLayout): HomeLayout {
    val rows = layout.rows.coerceIn(HomeLayout.MIN_ROWS, HomeLayout.MAX_ROWS)
    val seen = mutableSetOf<String>()
    val seenSingleTypes = mutableSetOf<String>()
    val occupied = mutableSetOf<Pair<Int, Int>>()
    val widgets = mutableListOf<HomeWidgetPlacement>()
    layout.widgets.forEach { widget ->
        if (widget.id.isBlank() || !seen.add(widget.id)) return@forEach
        if (widget.type in SINGLE_TYPES_ORDER && !seenSingleTypes.add(widget.type)) return@forEach
        val colSpan = widget.colSpan.coerceIn(1, HomeLayout.COLUMNS)
        val rowSpan = widget.rowSpan.coerceIn(1, 2)
        val col = widget.col.coerceIn(0, HomeLayout.COLUMNS - colSpan)
        val row = widget.row.coerceIn(0, rows - rowSpan)
        val cells = widget.copy(row = row, col = col, colSpan = colSpan, rowSpan = rowSpan).cells()
        if (cells.any { it in occupied }) return@forEach
        occupied += cells
        widgets += widget.copy(row = row, col = col, colSpan = colSpan, rowSpan = rowSpan)
    }
    return HomeLayout(rows, widgets)
}

private fun HomeWidgetPlacement.cells(): List<Pair<Int, Int>> {
    val cells = mutableListOf<Pair<Int, Int>>()
    for (r in row until row + rowSpan) {
        for (c in col until col + colSpan) cells += r to c
    }
    return cells
}

private fun overlaps(
    widgets: List<HomeWidgetPlacement>,
    excludeId: String?,
    row: Int,
    col: Int,
    colSpan: Int,
    rowSpan: Int,
): Boolean {
    val target = rectangleCells(row, col, colSpan, rowSpan)
    return widgets.any { widget ->
        widget.id != excludeId && widget.cells().any { it in target }
    }
}

private fun rectangleCells(
    row: Int,
    col: Int,
    colSpan: Int,
    rowSpan: Int,
): Set<Pair<Int, Int>> {
    val cells = mutableSetOf<Pair<Int, Int>>()
    for (r in row until row + rowSpan) {
        for (c in col until col + colSpan) cells += r to c
    }
    return cells
}

private fun placeWithSize(
    layout: HomeLayout,
    id: String,
    size: WidgetSize,
): HomeLayout? {
    val widget = layout.widgets.firstOrNull { it.id == id } ?: return null
    val others = layout.widgets.filterNot { it.id == id }
    val candidates = mutableListOf<Pair<Int, Int>>()
    candidates += widget.row to widget.col
    for (row in 0..(layout.rows - size.rows)) {
        for (col in 0..(HomeLayout.COLUMNS - size.columns)) {
            candidates += row to col
        }
    }
    candidates.firstOrNull { (row, col) ->
        !overlaps(others, null, row, col, size.columns, size.rows)
    }?.let { (row, col) ->
        return layout.copy(
            widgets = layout.widgets.map {
                if (it.id == id) it.copy(row = row, col = col, colSpan = size.columns, rowSpan = size.rows)
                else it
            },
        )
    }
    for (rows in (layout.rows + 1)..HomeLayout.MAX_ROWS) {
        for (row in 0..(rows - size.rows)) {
            for (col in 0..(HomeLayout.COLUMNS - size.columns)) {
                if (!overlaps(others, null, row, col, size.columns, size.rows)) {
                    return layout.copy(
                        rows = rows,
                        widgets = layout.widgets.map {
                            if (it.id == id) it.copy(row = row, col = col, colSpan = size.columns, rowSpan = size.rows)
                            else it
                        },
                    )
                }
            }
        }
    }
    return null
}

private fun folderEntries(
    folder: HomeWidgetPlacement,
    shortcuts: List<HomeShortcut>,
): List<HomeShortcut> {
    val byId = shortcuts.associateBy { it.id }
    return folder.shortcuts.mapNotNull { byId[it] }
}

private val SINGLE_TYPES_ORDER = setOf("weather", "today", "date", "hotwater", "scores")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeStylePickerSheet(
    currentStyle: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = listOf(
        Triple(AppSettings.HOME_STYLE_WIDGETS, "卡片组件", "自由拖拽拼接桌面大小卡片与文件夹（默认）"),
        Triple(AppSettings.HOME_STYLE_LAUNCHER, "桌面网格", "四列应用桌面排布，所有已装插件一屏直达"),
        Triple(AppSettings.HOME_STYLE_DIAL, "灵动圆盘", "可旋转圆盘快捷入口，中央实时展示课程状态"),
        Triple(AppSettings.HOME_STYLE_COMPACT, "极简清单", "今日课程摘要搭配高对比度单列插件列表"),
    )
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "选择主页样式",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            options.forEach { (id, title, desc) ->
                val selected = currentStyle == id
                LiquidGlassSurface(
                    cornerRadius = 16.dp,
                    alpha = if (selected) 0.96f else 0.86f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = if (selected) 1.5.dp else 0.8.dp,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            shape = RoundedCornerShape(16.dp),
                        )
                        .clickable { onPick(id) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (selected) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeSummaryBanner(
    week: Int,
    timetableEnabled: Boolean,
    todayCourses: List<TodayCourse>,
    todayFinished: Boolean,
    timetable: Timetable,
    weather: WeatherUi?,
    onOpenTimetable: () -> Unit,
    onOpenWeather: () -> Unit,
) {
    val next = todayCourses.firstOrNull()
    val nextPeriod = next?.let { timetable.period(it.slot.startPeriod) }
    val courseTitle = when {
        !timetableEnabled -> "课程表已停用"
        next != null -> "下节：${next.course.name}"
        todayFinished -> "今日课程已全部结束"
        else -> "今日无课 · 第 $week 周"
    }
    val courseSub = when {
        !timetableEnabled -> "前往插件管理开启"
        next != null -> buildString {
            if (nextPeriod != null) append("${nextPeriod.start} ")
            if (next.course.location.isNotBlank()) append("· ${next.course.location}")
        }.ifBlank { "第 ${next.slot.startPeriod}-${next.slot.endPeriod} 节" }
        else -> "点击进入完整课表"
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LiquidGlassSurface(
            cornerRadius = 18.dp,
            alpha = 0.90f,
            modifier = Modifier
                .weight(1.45f)
                .clickable(onClick = onOpenTimetable),
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text(
                    text = courseTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = courseSub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        LiquidGlassSurface(
            cornerRadius = 18.dp,
            alpha = 0.90f,
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onOpenWeather),
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text(
                    text = weather?.let { "${it.temperature}°C ${it.condition}" } ?: "校园天气",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = weather?.city ?: "点击查看预报",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun HomeLauncherMode(
    week: Int,
    timetableEnabled: Boolean,
    todayCourses: List<TodayCourse>,
    todayFinished: Boolean,
    timetable: Timetable,
    weather: WeatherUi?,
    loadingWeather: Boolean,
    apps: List<HomeAppEntry>,
    onOpenWeather: () -> Unit,
    onOpenApp: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HomeSummaryBanner(
            week = week,
            timetableEnabled = timetableEnabled,
            todayCourses = todayCourses,
            todayFinished = todayFinished,
            timetable = timetable,
            weather = weather,
            onOpenTimetable = { onOpenApp("timetable") },
            onOpenWeather = onOpenWeather,
        )

        LiquidGlassSurface(
            cornerRadius = 22.dp,
            alpha = 0.88f,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                apps.chunked(4).forEach { rowApps ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowApps.forEach { app ->
                            val accent = Color(app.accentHex)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onOpenApp(app.id) }
                                    .padding(vertical = 6.dp, horizontal = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(accent.copy(alpha = 0.16f))
                                        .border(
                                            1.dp,
                                            accent.copy(alpha = 0.42f),
                                            RoundedCornerShape(16.dp),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = NavIcons.icon(app.iconKey),
                                        contentDescription = app.title,
                                        tint = accent,
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = app.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        repeat(4 - rowApps.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeRadialDialMode(
    week: Int,
    timetableEnabled: Boolean,
    todayCourses: List<TodayCourse>,
    todayFinished: Boolean,
    timetable: Timetable,
    weather: WeatherUi?,
    apps: List<HomeAppEntry>,
    onOpenWeather: () -> Unit,
    onOpenApp: (String) -> Unit,
) {
    val pages = remember(apps) { apps.chunked(8).ifEmpty { listOf(emptyList()) } }
    var pageIdx by remember { mutableIntStateOf(0) }
    val safePage = pageIdx.coerceIn(0, pages.lastIndex)
    val ringApps = pages[safePage]
    var rotationDeg by remember { mutableFloatStateOf(-90f) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HomeSummaryBanner(
            week = week,
            timetableEnabled = timetableEnabled,
            todayCourses = todayCourses,
            todayFinished = todayFinished,
            timetable = timetable,
            weather = weather,
            onOpenTimetable = { onOpenApp("timetable") },
            onOpenWeather = onOpenWeather,
        )

        if (pages.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                pages.forEachIndexed { idx, _ ->
                    val selected = idx == safePage
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
                        },
                        modifier = Modifier.clickable { pageIdx = idx },
                    ) {
                        Text(
                            text = if (idx == 0) "常用圆盘" else "扩展圆盘 ${idx + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        LiquidGlassSurface(
            cornerRadius = 26.dp,
            alpha = 0.86f,
            modifier = Modifier.fillMaxWidth(),
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(376.dp)
                    .padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                val density = LocalDensity.current
                val centerPxX = with(density) { (maxWidth / 2).toPx() }
                val centerPxY = with(density) { (maxHeight / 2).toPx() }
                val orbitRadius = (minOf(maxWidth, maxHeight) / 2 - 42.dp).coerceAtLeast(88.dp)

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(safePage) {
                            var prevAngle = 0f
                            detectDragGestures(
                                onDragStart = { start ->
                                    prevAngle = (atan2(
                                        (start.y - centerPxY).toDouble(),
                                        (start.x - centerPxX).toDouble(),
                                    ) * 180.0 / PI).toFloat()
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val angle = (atan2(
                                        (change.position.y - centerPxY).toDouble(),
                                        (change.position.x - centerPxX).toDouble(),
                                    ) * 180.0 / PI).toFloat()
                                    var delta = angle - prevAngle
                                    if (delta > 180f) delta -= 360f
                                    if (delta < -180f) delta += 360f
                                    rotationDeg += delta
                                    prevAngle = angle
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    // Subtle orbit ring guide
                    Box(
                        modifier = Modifier
                            .size(orbitRadius * 2)
                            .border(
                                width = 1.2.dp,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                shape = CircleShape,
                            ),
                    )

                    // Center hub
                    val next = todayCourses.firstOrNull()
                    val nextStart = next?.let { timetable.period(it.slot.startPeriod)?.start }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f),
                        tonalElevation = 4.dp,
                        modifier = Modifier
                            .size(116.dp)
                            .border(
                                1.5.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                CircleShape,
                            )
                            .clickable { onOpenApp("timetable") },
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = "第 $week 周",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = next?.course?.name ?: if (todayFinished) "今日已结束" else "今日无课",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (nextStart != null) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = nextStart,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }

                    // Orbital plugin nodes
                    val count = ringApps.size.coerceAtLeast(1)
                    ringApps.forEachIndexed { idx, app ->
                        val angleRad = (rotationDeg + idx * (360f / count)) * PI / 180.0
                        val dx = orbitRadius * cos(angleRad).toFloat()
                        val dy = orbitRadius * sin(angleRad).toFloat()
                        val accent = Color(app.accentHex)
                        Column(
                            modifier = Modifier
                                .offset(x = dx, y = dy)
                                .width(66.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onOpenApp(app.id) }
                                .padding(vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.96f))
                                    .border(1.5.dp, accent.copy(alpha = 0.72f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = NavIcons.icon(app.iconKey),
                                    contentDescription = app.title,
                                    tint = accent,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                            ) {
                                Text(
                                    text = app.title,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        Text(
            text = "拖动圆盘旋转位置 · 点击中心查看完整课表",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun HomeCompactListMode(
    todayCourses: List<TodayCourse>,
    todayFinished: Boolean,
    timetable: Timetable,
    timetableEnabled: Boolean,
    weather: WeatherUi?,
    apps: List<HomeAppEntry>,
    onOpenWeather: () -> Unit,
    onOpenApp: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HomeSummaryBanner(
            week = WeekMath.currentWeek(
                today = LocalDate.now(),
                semesterStart = WeekMath.parseDate(timetable.semesterStart),
                totalWeeks = timetable.totalWeeks,
            ),
            timetableEnabled = timetableEnabled,
            todayCourses = todayCourses,
            todayFinished = todayFinished,
            timetable = timetable,
            weather = weather,
            onOpenTimetable = { onOpenApp("timetable") },
            onOpenWeather = onOpenWeather,
        )

        LiquidGlassSurface(
            cornerRadius = 20.dp,
            alpha = 0.90f,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                apps.forEachIndexed { idx, app ->
                    val accent = Color(app.accentHex)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenApp(app.id) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = NavIcons.icon(app.iconKey),
                                contentDescription = app.title,
                                tint = accent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (app.subtitle.isNotBlank()) {
                                Text(
                                    text = app.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Icon(
                            Icons.Filled.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (idx != apps.lastIndex) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * iOS-style hold-to-edit & hold-to-drag gesture:
 * - Short taps in normal mode and vertical scroll swipes are never consumed.
 * - Holding within touchSlop for [holdDurationMs] lifts the widget and begins dragging.
 * - Accidental short taps on widgets while already in edit mode are swallowed so pages don't open.
 */
private suspend fun PointerInputScope.detectHoldThenDrag(
    holdDurationMs: () -> Long,
    onHoldStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
) {
    val touchSlop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val pointerId = down.id
        val downPosition = down.position
        val waitMs = holdDurationMs()
        val isShortEditHold = waitMs <= EDIT_DRAG_HOLD_MS
        var cancelledBeforeHold = false

        withTimeoutOrNull(waitMs) {
            while (true) {
                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == pointerId }
                if (change == null) {
                    cancelledBeforeHold = true
                    break
                }
                if (!change.pressed) {
                    // Swallow short tap on widget body while already in edit mode so plugins don't launch.
                    if (isShortEditHold) change.consume()
                    cancelledBeforeHold = true
                    break
                }
                if ((change.position - downPosition).getDistance() > touchSlop) {
                    cancelledBeforeHold = true
                    break
                }
            }
        }
        if (cancelledBeforeHold) return@awaitEachGesture

        onHoldStart()
        while (true) {
            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == pointerId }
            if (change == null) {
                onDragCancel()
                break
            }
            if (!change.pressed) {
                change.consume()
                onDragEnd()
                break
            }
            val delta = change.positionChange()
            change.consume()
            if (delta != Offset.Zero) {
                onDrag(delta)
            }
        }
    }
}

/** Long-press detector on empty home canvas space (enters edit mode like iOS Home Screen). */
private suspend fun PointerInputScope.detectHoldOnly(
    holdDurationMs: Long,
    onHoldTriggered: () -> Unit,
) {
    val touchSlop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = true)
        val pointerId = down.id
        val downPosition = down.position
        var cancelled = false

        withTimeoutOrNull(holdDurationMs) {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == pointerId }
                if (change == null || !change.pressed || change.isConsumed) {
                    cancelled = true
                    break
                }
                if ((change.position - downPosition).getDistance() > touchSlop) {
                    cancelled = true
                    break
                }
            }
        }
        if (!cancelled) {
            onHoldTriggered()
        }
    }
}
