package com.openschedule.feature.timetable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openschedule.core.data.InstalledModule
import com.openschedule.core.data.ModuleManifest
import com.openschedule.core.model.Course
import com.openschedule.core.model.WeekMath
import com.openschedule.core.ui.EmptyState
import com.openschedule.core.ui.LocalFloatingNavSpace
import com.openschedule.core.ui.WebCaptureDialog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private data class WebTarget(
    val name: String,
    val url: String,
    val module: InstalledModule? = null,
)

@Composable
fun TimetableScreen(
    viewModel: TimetableViewModel,
    onOpenSettings: () -> Unit = {},
    onOpenAccountSettings: () -> Unit = {},
) {
    val timetable by viewModel.timetable.collectAsStateWithLifecycle()
    val timetables by viewModel.timetables.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val week by viewModel.week.collectAsStateWithLifecycle()
    val campusAccount = viewModel.campusAccount?.collectAsStateWithLifecycle()?.value
    val importers by viewModel.importers.collectAsStateWithLifecycle()
    val webModules by viewModel.webModules.collectAsStateWithLifecycle()
    val importerModules = webModules.filter {
        it.enabled &&
            it.manifest.type == ModuleManifest.TYPE_WEB_IMPORTER &&
            it.manifest.startUrl.isNotBlank()
    }
    val loadingImporters by viewModel.loadingImporters.collectAsStateWithLifecycle()
    val importing by viewModel.importing.collectAsStateWithLifecycle()
    val pendingImport by viewModel.pendingImport.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current
    var showSwitcher by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var webTarget by remember { mutableStateOf<WebTarget?>(null) }
    var editing by remember { mutableStateOf<Course?>(null) }
    var editorOpen by remember { mutableStateOf(false) }
    var defaultDay by remember { mutableStateOf(1) }
    var defaultPeriod by remember { mutableStateOf(1) }

    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        viewModel.consumeMessage()
    }
    LaunchedEffect(error, webTarget) {
        if (webTarget != null) return@LaunchedEffect
        val text = error ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        viewModel.consumeError()
    }
    LaunchedEffect(pendingImport) {
        if (pendingImport == null) return@LaunchedEffect
        webTarget = null
        showImport = false
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            TimetableHeader(
                title = timetable.name.ifBlank { "课表" },
                onSwitch = { showSwitcher = true },
                onAdd = {
                    editing = null
                    defaultDay = 1
                    defaultPeriod = 1
                    editorOpen = true
                },
                onImport = { showImport = true },
                onSettings = onOpenSettings,
            )

            val todayWeek = remember(timetable.semesterStart, timetable.totalWeeks) {
                WeekMath.currentWeek(
                    today = LocalDate.now(),
                    semesterStart = WeekMath.parseDate(timetable.semesterStart),
                    totalWeeks = timetable.totalWeeks,
                )
            }

            WeekStrip(
                week = week,
                currentWeek = todayWeek,
                totalWeeks = timetable.totalWeeks,
                semesterStart = timetable.semesterStart,
                weekStartDay = settings.weekStartDay,
                onSelect = viewModel::setWeek,
                onToday = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    viewModel.goToCurrentWeek()
                },
                onStartDateChange = viewModel::saveSemesterStart,
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(week, timetable.totalWeeks) {
                        val threshold = maxOf(56.dp.toPx(), size.width * 0.1f)
                        var dragged = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { dragged = 0f },
                            onDragCancel = { dragged = 0f },
                            onHorizontalDrag = { change, dragAmount ->
                                dragged += dragAmount
                                change.consume()
                            },
                            onDragEnd = {
                                val direction = when {
                                    dragged <= -threshold -> 1
                                    dragged >= threshold -> -1
                                    else -> 0
                                }
                                val target = (week + direction)
                                    .coerceIn(1, timetable.totalWeeks)
                                if (direction != 0 && target != week) {
                                    haptics.performHapticFeedback(
                                        HapticFeedbackType.TextHandleMove,
                                    )
                                    viewModel.setWeek(target)
                                }
                            },
                        )
                    },
            ) {
                TimetableGrid(
                    timetable = timetable,
                    settings = settings,
                    week = week,
                    onCourseClick = { course ->
                        editing = course
                        editorOpen = true
                    },
                    onEmptyClick = { day, period ->
                        editing = null
                        defaultDay = day
                        defaultPeriod = period
                        editorOpen = true
                    },
                )

                if (timetable.courses.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 20.dp),
                    ) {
                        EmptyState(
                            icon = Icons.Filled.CalendarMonth,
                            title = "还没有课程",
                            hint = "",
                            action = {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TextButton(onClick = {
                                        editing = null
                                        editorOpen = true
                                    }) { Text("添加") }
                                    TextButton(
                                        onClick = {
                                            if (campusAccount?.isConfigured == true) {
                                                val today = LocalDate.now()
                                                val yr = if (today.monthValue >= 8) today.year else today.year - 1
                                                viewModel.importFromCampusAccount(yr, 1)
                                            } else {
                                                showImport = true
                                            }
                                        },
                                    ) { Text(if (campusAccount?.isConfigured == true) "一键导入" else "导入") }
                                }
                            },
                        )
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

    if (showSwitcher) {
        TimetableSwitcherSheet(
            collection = timetables,
            onSwitch = viewModel::switchTimetable,
            onCreate = viewModel::createTimetable,
            onRename = viewModel::renameTimetable,
            onDelete = viewModel::deleteTimetable,
            onDismiss = { showSwitcher = false },
        )
    }

    if (editorOpen) {
        CourseEditorSheet(
            timetable = timetable,
            settings = settings,
            initial = editing,
            defaultDay = defaultDay,
            defaultPeriod = defaultPeriod,
            onDismiss = {
                editorOpen = false
                editing = null
            },
            onSave = viewModel::upsertCourse,
            onDelete = { viewModel.deleteCourse(it.id) },
        )
    }

    if (showImport) {
        ImportSheet(
            importers = importers,
            loading = loadingImporters,
            importing = importing,
            onRefresh = viewModel::refreshImporters,
            onImport = viewModel::importTimetable,
            onOpenWeb = { name, url ->
                showImport = false
                webTarget = WebTarget(name, url)
            },
            modules = importerModules,
            onOpenModule = { module ->
                showImport = false
                webTarget = WebTarget(
                    name = module.manifest.name,
                    url = module.manifest.startUrl,
                    module = module,
                )
            },
            campusAccount = campusAccount,
            onDirectCampusImport = viewModel::importFromCampusAccount,
            onOpenAccountSettings = onOpenAccountSettings,
            onDismiss = { showImport = false },
        )
    }

    webTarget?.let { target ->
        WebCaptureDialog(
            title = target.name,
            startUrl = target.url,
            hint = "登录并打开课表页，再点导入",
            actionLabel = "导入",
            busy = importing,
            error = error,
            onErrorConsumed = viewModel::consumeError,
            onCapture = { pages ->
                val module = target.module
                if (module != null) {
                    viewModel.importModule(module, pages)
                } else {
                    viewModel.importHtml(pages, "${target.name}课表")
                }
            },
            onClose = {
                webTarget = null
                viewModel.consumeError()
            },
        )
    }

    pendingImport?.let { preview ->
        ImportPreviewSheet(
            preview = preview,
            onReplace = { viewModel.commitPendingImport(createNew = false) },
            onCreateNew = { viewModel.commitPendingImport(createNew = true) },
            onDismiss = viewModel::dismissPendingImport,
        )
    }
}

@Composable
private fun TimetableHeader(
    title: String,
    onSwitch: () -> Unit,
    onAdd: () -> Unit,
    onImport: () -> Unit,
    onSettings: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onSwitch)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = "切换课表",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(start = 2.dp)
                    .size(24.dp),
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "更多操作")
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
            ) {
                DropdownMenuItem(
                    text = { Text("添加课程") },
                    onClick = {
                        menuOpen = false
                        onAdd()
                    },
                    leadingIcon = {
                        Icon(Icons.Filled.Add, contentDescription = null)
                    },
                )
                DropdownMenuItem(
                    text = { Text("导入课表") },
                    onClick = {
                        menuOpen = false
                        onImport()
                    },
                    leadingIcon = {
                        Icon(Icons.Filled.UploadFile, contentDescription = null)
                    },
                )
                DropdownMenuItem(
                    text = { Text("课表设置") },
                    onClick = {
                        menuOpen = false
                        onSettings()
                    },
                    leadingIcon = {
                        Icon(Icons.Filled.Settings, contentDescription = null)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun WeekStrip(
    week: Int,
    currentWeek: Int,
    totalWeeks: Int,
    semesterStart: String,
    weekStartDay: Int,
    onSelect: (Int) -> Unit,
    onToday: () -> Unit,
    onStartDateChange: (String) -> Unit,
) {
    var pickerOpen by remember { mutableStateOf(false) }
    var startPickerOpen by remember { mutableStateOf(false) }
    val isOtherWeek = week != currentWeek
    val pillBg by animateColorAsState(
        targetValue = if (isOtherWeek) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        animationSpec = tween(220),
        label = "weekPillBg",
    )
    val pillFg by animateColorAsState(
        targetValue = if (isOtherWeek) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(220),
        label = "weekPillFg",
    )
    val startDate = WeekMath.parseDate(semesterStart)
    val rangeStart = startDate?.let { WeekMath.dateOfWeekDay(it, week, 1, weekStartDay) }
    val rangeEnd = startDate?.let { WeekMath.dateOfWeekDay(it, week, 7, weekStartDay) }
    val rangeLabel = if (rangeStart != null && rangeEnd != null) {
        "${rangeStart.monthValue}.${rangeStart.dayOfMonth} – " +
            "${rangeEnd.monthValue}.${rangeEnd.dayOfMonth}"
    } else {
        ""
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 8.dp, top = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = pillBg,
            border = if (isOtherWeek) {
                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.72f))
            } else {
                null
            },
            tonalElevation = if (isOtherWeek) 3.dp else 1.dp,
            shadowElevation = if (isOtherWeek) 2.dp else 0.dp,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { if (week > 1) onSelect(week - 1) },
                    enabled = week > 1,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        Icons.Filled.ChevronLeft,
                        contentDescription = "上一周",
                        tint = if (week > 1) pillFg else pillFg.copy(alpha = 0.35f),
                        modifier = Modifier.size(20.dp),
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .combinedClickable(
                            onClick = { pickerOpen = true },
                            onDoubleClick = onToday,
                        )
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "第 $week 周",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isOtherWeek) FontWeight.Bold else FontWeight.Medium,
                        color = pillFg,
                        textAlign = TextAlign.Center,
                    )
                    AnimatedVisibility(
                        visible = isOtherWeek,
                        enter = scaleIn(tween(200)) + fadeIn(tween(180)),
                        exit = scaleOut(tween(160)) + fadeOut(tween(140)),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                                .clickable(onClick = onToday),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Replay,
                                contentDescription = "返回本周",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
                IconButton(
                    onClick = { if (week < totalWeeks) onSelect(week + 1) },
                    enabled = week < totalWeeks,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = "下一周",
                        tint = if (week < totalWeeks) pillFg else pillFg.copy(alpha = 0.35f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = if (startDate == null) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            },
            tonalElevation = if (startDate == null) 0.dp else 1.dp,
            modifier = Modifier
                .weight(1f)
                .padding(start = 8.dp)
                .clickable { startPickerOpen = true },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.CalendarMonth,
                    contentDescription = "设置开学日期",
                    tint = if (startDate == null) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(18.dp),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                ) {
                    Text(
                        text = startDate?.let {
                            "${it.monthValue} 月 ${it.dayOfMonth} 日开学"
                        } ?: "设置开学日期",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (startDate == null) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (rangeLabel.isNotBlank()) {
                        Text(
                            text = rangeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (startDate == null) {
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }

    if (startPickerOpen) {
        val initial = startDate
            ?.atStartOfDay(ZoneOffset.UTC)
            ?.toInstant()
            ?.toEpochMilli()
            ?: LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initial)
        DatePickerDialog(
            onDismissRequest = { startPickerOpen = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        val date = Instant.ofEpochMilli(millis)
                            .atZone(ZoneOffset.UTC)
                            .toLocalDate()
                        onStartDateChange(date.toString())
                    }
                    startPickerOpen = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { startPickerOpen = false }) { Text("取消") }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (pickerOpen) {
        AlertDialog(
            onDismissRequest = { pickerOpen = false },
            title = { Text("选择周次") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        (1..totalWeeks).forEach { value ->
                            val selected = value == week
                            val isCurrent = value == currentWeek
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = when {
                                    selected -> MaterialTheme.colorScheme.primary
                                    isCurrent -> MaterialTheme.colorScheme.primaryContainer
                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                },
                                border = if (isCurrent && !selected) {
                                    BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                                } else {
                                    null
                                },
                                modifier = Modifier
                                    .size(width = 44.dp, height = 36.dp)
                                    .clickable {
                                        onSelect(value)
                                        pickerOpen = false
                                    },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = value.toString(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected || isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        color = when {
                                            selected -> MaterialTheme.colorScheme.onPrimary
                                            isCurrent -> MaterialTheme.colorScheme.onPrimaryContainer
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (isOtherWeek) {
                        TextButton(
                            onClick = {
                                onToday()
                                pickerOpen = false
                            },
                        ) { Text("本周") }
                    }
                    TextButton(onClick = { pickerOpen = false }) { Text("关闭") }
                }
            },
        )
    }
}
