package com.openschedule.feature.settings

import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openschedule.core.data.AnnouncementStore
import com.openschedule.core.data.AppLog
import com.openschedule.core.data.CampusAccountStore
import com.openschedule.core.data.CampusLoginResult
import com.openschedule.core.model.MAX_NAV_SLOTS
import com.openschedule.core.model.NavSlot
import com.openschedule.core.model.ThemeMode
import com.openschedule.core.ui.IconPickerDialog
import com.openschedule.core.ui.LocalFloatingNavSpace
import com.openschedule.core.ui.NavIcons
import com.openschedule.core.ui.ScreenHeader
import com.openschedule.core.ui.SectionTitle
import com.openschedule.core.ui.SettingsCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    hiddenPluginIds: Set<String> = emptySet(),
    announcementStore: AnnouncementStore,
    updateViewModel: UpdateViewModel,
    campusAccountStore: CampusAccountStore? = null,
    onCampusAccountChanged: () -> Unit = {},
    onReplayOnboarding: () -> Unit = {},
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val announcements by announcementStore.announcements.collectAsStateWithLifecycle()
    val announcementReadIds by announcementStore.readIds.collectAsStateWithLifecycle()
    val announcementUnread = announcements.count { it.id !in announcementReadIds }
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val versionName = remember(context) { appVersionName(context) }
    val nav = settings.nav
        .sortedBy { it.order }
        .filterNot { it.id in hiddenPluginIds }
    val visibleCount = nav.count { it.visible }

    var iconPickerFor by remember { mutableStateOf<NavSlot?>(null) }
    var renaming by remember { mutableStateOf<NavSlot?>(null) }
    var showWallpaper by remember { mutableStateOf(false) }
    var showAnnouncements by remember { mutableStateOf(false) }
    var exportingLog by remember { mutableStateOf(false) }
    var showSponsor by remember { mutableStateOf(false) }
    var showUpdate by remember { mutableStateOf(false) }
    var navExpanded by remember { mutableStateOf(false) }
    var isDraggingNav by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()
    val wallpaperStatus = when {
        settings.pageWallpapers.isNotEmpty() && settings.appWallpaper != null ->
            "全局 + ${settings.pageWallpapers.size} 页"

        settings.pageWallpapers.isNotEmpty() -> "按页面"
        settings.appWallpaper != null -> "全局"
        else -> "未设置"
    }

    if (showWallpaper) {
        WallpaperSettingsScreen(
            viewModel = viewModel,
            hiddenPluginIds = hiddenPluginIds,
            onBack = { showWallpaper = false },
        )
        return
    }

    if (showAnnouncements) {
        AnnouncementHistoryScreen(
            store = announcementStore,
            onBack = { showAnnouncements = false },
        )
        return
    }

    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        viewModel.consumeMessage()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            ScreenHeader(title = "设置")

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState, enabled = !isDraggingNav)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = LocalFloatingNavSpace.current + 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
            if (campusAccountStore != null) {
                CampusAccountSection(
                    store = campusAccountStore,
                    onChanged = onCampusAccountChanged,
                )
            }
            DesktopWidgetsSection()
            SectionTitle("外观")
            SettingsCard {
                Column(modifier = Modifier.padding(vertical = 10.dp)) {
                    Text("主题", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.size(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ThemeChoice("系统", Icons.Filled.BrightnessAuto, settings.themeMode == ThemeMode.SYSTEM) {
                            viewModel.update { it.copy(themeMode = ThemeMode.SYSTEM) }
                        }
                        ThemeChoice("浅色", Icons.Filled.LightMode, settings.themeMode == ThemeMode.LIGHT) {
                            viewModel.update { it.copy(themeMode = ThemeMode.LIGHT) }
                        }
                        ThemeChoice("深色", Icons.Filled.DarkMode, settings.themeMode == ThemeMode.DARK) {
                            viewModel.update { it.copy(themeMode = ThemeMode.DARK) }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showWallpaper = true }
                        .padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.Image,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "壁纸",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 10.dp),
                    )
                    Text(
                        text = wallpaperStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SectionTitle("底部导航 $visibleCount/$MAX_NAV_SLOTS")
            SettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { navExpanded = !navExpanded }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "导航项与排序",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "$visibleCount/$MAX_NAV_SLOTS",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                    Icon(
                        imageVector = if (navExpanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = if (navExpanded) "收起" else "展开",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (navExpanded) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (nav.isEmpty()) {
                        Text(
                            text = "暂无可配置项",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 14.dp),
                        )
                    } else {
                        NavReorderList(
                            items = nav,
                            visibleCount = visibleCount,
                            onPickIcon = { iconPickerFor = it },
                            onRename = { renaming = it },
                            onToggleVisible = { id, checked ->
                                viewModel.setNavVisible(id, checked, hiddenPluginIds)
                            },
                            onReorder = { orderedIds -> viewModel.reorderNav(orderedIds) },
                            onDraggingChange = { dragging -> isDraggingNav = dragging },
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    var opacity by remember(settings.navOpacity) {
                        mutableFloatStateOf(settings.navOpacity)
                    }
                    Column(modifier = Modifier.padding(vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("透明度", style = MaterialTheme.typography.bodyLarge)
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = "${(opacity * 100).roundToInt()}%",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Slider(
                            value = opacity,
                            onValueChange = { opacity = it },
                            onValueChangeFinished = {
                                viewModel.update { it.copy(navOpacity = opacity) }
                            },
                            valueRange = com.openschedule.core.model.AppSettings.MIN_NAV_OPACITY..1f,
                        )
                    }
                }
                }

            SectionTitle("公告与引导")
            SettingsCard {
                AboutRow(
                    icon = Icons.Filled.Campaign,
                    title = "历史公告",
                    value = when {
                        announcementUnread > 0 -> "$announcementUnread 条未读"
                        announcements.isNotEmpty() -> "全部已读"
                        else -> "暂无"
                    },
                    onClick = { showAnnouncements = true },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                AboutRow(
                    icon = Icons.Filled.AutoAwesome,
                    title = "新手引导",
                    value = "功能介绍与初始化",
                    onClick = onReplayOnboarding,
                )
            }

            SectionTitle("反馈与日志")
            SettingsCard {
                AboutRow(
                    icon = Icons.Filled.Feedback,
                    title = "反馈",
                    value = "GitHub Issues",
                    onClick = {
                        val opened = runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(FEEDBACK_URL)))
                        }.isSuccess
                        if (!opened) {
                            scope.launch { snackbar.showSnackbar("没有可用的浏览器") }
                        }
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                AboutRow(
                    icon = Icons.Filled.Groups,
                    title = "反馈群",
                    value = FEEDBACK_GROUP,
                    onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(
                            ClipData.newPlainText("反馈群", FEEDBACK_GROUP),
                        )
                        scope.launch { snackbar.showSnackbar("群号已复制") }
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                AboutRow(
                    icon = Icons.Filled.Description,
                    title = "导出日志",
                    value = if (exportingLog) "正在导出" else null,
                    onClick = {
                        if (!exportingLog) {
                            exportingLog = true
                            scope.launch {
                                val file = withContext(Dispatchers.IO) {
                                    runCatching { AppLog.export(context) }.getOrNull()
                                }
                                if (file == null) {
                                    exportingLog = false
                                    snackbar.showSnackbar("日志导出失败")
                                    return@launch
                                }
                                AppLog.i("Settings", "导出日志 ${file.name}")
                                val uri = runCatching {
                                    FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        file,
                                    )
                                }.getOrNull()
                                exportingLog = false
                                if (uri == null) {
                                    snackbar.showSnackbar("日志导出失败")
                                    return@launch
                                }
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    putExtra(Intent.EXTRA_SUBJECT, "开源大学运行日志")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                val opened = runCatching {
                                    context.startActivity(Intent.createChooser(send, "分享日志"))
                                }.isSuccess
                                if (!opened) snackbar.showSnackbar("没有可用的分享应用")
                            }
                        }
                    },
                )
            }

            SectionTitle("关于")
            SettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("开源大学", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "OpeningSchool",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "v$versionName",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                AboutRow(
                    icon = Icons.Filled.Person,
                    title = "作者",
                    value = AUTHOR,
                    onClick = null,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                AboutRow(
                    icon = Icons.Filled.SystemUpdate,
                    title = "检查更新",
                    value = when (val state = updateState) {
                        is UpdateState.Available -> state.info.version
                        is UpdateState.Downloading -> "下载中"
                        is UpdateState.Ready -> "待安装"
                        is UpdateState.UpToDate -> "已是最新"
                        else -> null
                    },
                    onClick = {
                        showUpdate = true
                        when (updateState) {
                            is UpdateState.Idle,
                            is UpdateState.UpToDate,
                            is UpdateState.Failed,
                            -> updateViewModel.check()

                            else -> Unit
                        }
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Extension,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "自动更新插件",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 10.dp),
                    )
                    Switch(
                        checked = settings.autoUpdatePlugins,
                        onCheckedChange = { enabled ->
                            viewModel.update { it.copy(autoUpdatePlugins = enabled) }
                        },
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                AboutRow(
                    icon = Icons.Filled.Favorite,
                    title = "赞助",
                    value = null,
                    onClick = { showSponsor = true },
                )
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

    iconPickerFor?.let { slot ->
        IconPickerDialog(
            currentKey = slot.iconKey,
            onPick = { key ->
                viewModel.setNavIcon(slot.id, key)
                iconPickerFor = null
            },
            onDismiss = { iconPickerFor = null },
        )
    }

    renaming?.let { slot ->
        NavLabelDialog(
            initial = slot.label.ifBlank { slot.id },
            onSave = { label ->
                viewModel.setNavLabel(slot.id, label)
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }

    if (showUpdate) {
        UpdateSheet(
            state = updateState,
            currentVersion = versionName,
            onCheck = updateViewModel::check,
            onDownload = updateViewModel::download,
            onInstall = {
                if (!updateViewModel.install()) {
                    scope.launch {
                        snackbar.showSnackbar("无法启动安装器，请允许安装未知应用")
                    }
                }
            },
            onOpenRelease = updateViewModel::openReleasePage,
            onIgnore = {
                updateViewModel.ignoreCurrentUpdate()
                showUpdate = false
            },
            onDismiss = { showUpdate = false },
        )
    }

    if (showSponsor) {
        SponsorSheet(onDismiss = { showSponsor = false })
    }
}

private enum class SponsorPlatform { WECHAT, ALIPAY }

@Composable
private fun NavReorderList(
    items: List<NavSlot>,
    visibleCount: Int,
    onPickIcon: (NavSlot) -> Unit,
    onRename: (NavSlot) -> Unit,
    onToggleVisible: (String, Boolean) -> Unit,
    onReorder: (List<String>) -> Unit,
    onDraggingChange: (Boolean) -> Unit,
) {
    val rowHeight = 58.dp
    val handleWidth = 40.dp
    val density = LocalDensity.current
    val rowHeightPx = with(density) { rowHeight.toPx() }
    val haptic = LocalHapticFeedback.current

    var localOrder by remember { mutableStateOf(items) }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragTopPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(items, draggingId) {
        if (draggingId == null) {
            localOrder = items
        }
    }
    LaunchedEffect(draggingId) {
        onDraggingChange(draggingId != null)
    }

    val currentOrder by rememberUpdatedState(localOrder)
    val currentOnReorder by rememberUpdatedState(onReorder)

    fun startDragAtY(touchY: Float) {
        val list = currentOrder
        if (list.size <= 1) return
        val idx = (touchY / rowHeightPx).toInt().coerceIn(0, list.lastIndex)
        draggingId = list[idx].id
        dragTopPx = idx * rowHeightPx
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun stepDrag(deltaY: Float) {
        val activeId = draggingId ?: return
        val list = currentOrder
        val maxTop = ((list.size - 1).coerceAtLeast(0)) * rowHeightPx
        val nextTop = (dragTopPx + deltaY).coerceIn(0f, maxTop)
        dragTopPx = nextTop

        var working = list
        var idx = working.indexOfFirst { it.id == activeId }
        var moved = false
        while (idx >= 0) {
            val targetIdx = when {
                idx < working.lastIndex && nextTop > (idx + 0.56f) * rowHeightPx -> idx + 1
                idx > 0 && nextTop < (idx - 0.56f) * rowHeightPx -> idx - 1
                else -> idx
            }
            if (targetIdx == idx) break
            val mutable = working.toMutableList()
            val item = mutable.removeAt(idx)
            mutable.add(targetIdx, item)
            working = mutable
            idx = targetIdx
            moved = true
        }
        if (moved) {
            localOrder = working
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    fun finishDrag() {
        if (draggingId == null) return
        val finalIds = currentOrder.map { it.id }
        draggingId = null
        currentOnReorder(finalIds)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight * localOrder.size)
            .pointerInput(rowHeightPx) {
                detectNavHoldDrag(
                    holdMillis = NAV_ROW_HOLD_MS,
                    onDragStart = { startY -> startDragAtY(startY) },
                    onDragY = { deltaY -> stepDrag(deltaY) },
                    onDragFinish = { finishDrag() },
                )
            },
    ) {
        localOrder.forEach { slot ->
            key(slot.id) {
                val visualIndex = localOrder.indexOfFirst { it.id == slot.id }.coerceAtLeast(0)
                val isDragging = draggingId == slot.id
                val targetY = visualIndex * rowHeightPx
                val animatedY by animateFloatAsState(
                    targetValue = if (isDragging) dragTopPx else targetY,
                    animationSpec = spring(
                        dampingRatio = 0.82f,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                    label = "navRowY",
                )
                val scale by animateFloatAsState(
                    targetValue = if (isDragging) 1.025f else 1f,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "navRowScale",
                )
                val elevation by animateDpAsState(
                    targetValue = if (isDragging) 10.dp else 0.dp,
                    label = "navRowElevation",
                )
                val actualY = if (isDragging) dragTopPx else animatedY

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isDragging) {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    } else {
                        Color.Transparent
                    },
                    shadowElevation = elevation,
                    border = if (isDragging) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                    } else {
                        null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(rowHeight)
                        .zIndex(if (isDragging) 10f else 0f)
                        .graphicsLayer {
                            translationY = actualY
                            scaleX = scale
                            scaleY = scale
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier.size(handleWidth),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DragHandle,
                                contentDescription = "拖动排序",
                                tint = if (isDragging) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                },
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(onClick = { onPickIcon(slot) }) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                Box(
                                    modifier = Modifier.size(36.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = NavIcons.icon(slot.iconKey),
                                        contentDescription = "更换图标",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = draggingId == null) { onRename(slot) }
                                .padding(start = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = slot.label.ifBlank { slot.id },
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = "重命名",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(start = 6.dp)
                                    .size(14.dp),
                            )
                        }
                        if (slot.id == "settings") {
                            Text(
                                text = "固定",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 8.dp, end = 6.dp),
                            )
                        } else {
                            Switch(
                                checked = slot.visible,
                                onCheckedChange = { onToggleVisible(slot.id, it) },
                                enabled = slot.visible || visibleCount < MAX_NAV_SLOTS,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        }
                    }
                }
            }
        }

        // Stationary drag-handle rail over the left grip icons: deliberate hold prevents accidental scroll hijack.
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(width = handleWidth, height = rowHeight * localOrder.size)
                .zIndex(20f)
                .pointerInput(rowHeightPx) {
                    detectNavHoldDrag(
                        holdMillis = NAV_HANDLE_HOLD_MS,
                        onDragStart = { startY -> startDragAtY(startY) },
                        onDragY = { deltaY -> stepDrag(deltaY) },
                        onDragFinish = { finishDrag() },
                    )
                },
        )
    }
}

private const val NAV_HANDLE_HOLD_MS = 520L
private const val NAV_ROW_HOLD_MS = 650L

private suspend fun PointerInputScope.detectNavHoldDrag(
    holdMillis: Long,
    onDragStart: (startY: Float) -> Unit,
    onDragY: (deltaY: Float) -> Unit,
    onDragFinish: () -> Unit,
) {
    val touchSlop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val pointerId = down.id
        val startPos = down.position

        // Require a steady hold without moving past touchSlop so normal page scrolling never triggers reorder.
        var holdCompleted = true
        try {
            withTimeout(holdMillis) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == pointerId } ?: run {
                        holdCompleted = false
                        break
                    }
                    if (!change.pressed || change.isConsumed) {
                        holdCompleted = false
                        break
                    }
                    if ((change.position - startPos).getDistance() > touchSlop) {
                        holdCompleted = false
                        break
                    }
                }
            }
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            // Held steadily for holdMillis — engage drag reorder.
        }

        if (!holdCompleted) return@awaitEachGesture

        onDragStart(startPos.y)
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                if (!change.pressed) {
                    change.consume()
                    break
                }
                val dy = change.positionChange().y
                change.consume()
                if (dy != 0f) onDragY(dy)
            }
        } finally {
            onDragFinish()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SponsorSheet(onDismiss: () -> Unit) {
    var platform by remember { mutableStateOf(SponsorPlatform.WECHAT) }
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
                .padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("赞助开源大学", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "感谢支持。赞助用于持续维护和更新，纯属自愿，不影响任何功能。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = platform == SponsorPlatform.WECHAT,
                    onClick = { platform = SponsorPlatform.WECHAT },
                    label = { Text("微信") },
                )
                FilterChip(
                    selected = platform == SponsorPlatform.ALIPAY,
                    onClick = { platform = SponsorPlatform.ALIPAY },
                    label = { Text("支付宝") },
                )
            }
            Crossfade(
                targetState = platform,
                animationSpec = tween(durationMillis = 180),
                label = "sponsorQr",
            ) { selected ->
                val (resource, description, ratio) = when (selected) {
                    SponsorPlatform.WECHAT -> Triple(
                        R.drawable.sponsor_wechat,
                        "微信收款二维码",
                        800f / 1090f,
                    )

                    SponsorPlatform.ALIPAY -> Triple(
                        R.drawable.sponsor_alipay,
                        "支付宝收款二维码",
                        800f / 1201f,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.White,
                    modifier = Modifier.fillMaxWidth(0.88f),
                ) {
                    Image(
                        painter = painterResource(resource),
                        contentDescription = description,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(ratio)
                            .padding(10.dp),
                    )
                }
            }
            Text(
                text = if (platform == SponsorPlatform.WECHAT) "微信扫一扫" else "支付宝扫一扫",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpdateSheet(
    state: UpdateState,
    currentVersion: String,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onOpenRelease: () -> Unit,
    onIgnore: () -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("软件更新", style = MaterialTheme.typography.titleLarge)
            when (state) {
                UpdateState.Idle -> {
                    Text("检查是否有新版本", style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = onCheck, modifier = Modifier.fillMaxWidth()) {
                        Text("检查更新")
                    }
                }

                UpdateState.Checking -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("正在检查更新…", style = MaterialTheme.typography.bodyMedium)
                }

                is UpdateState.UpToDate -> {
                    Text("已是最新版本", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "当前 v${state.currentVersion} · 最新 v${state.latestVersion}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onCheck) { Text("重新检查") }
                }

                is UpdateState.Available -> {
                    Text(
                        text = "发现新版本 ${state.info.version}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "当前 v$currentVersion",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.info.notes.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = state.info.notes,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                                maxLines = 10,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Text(
                        text = "安装包 ${formatUpdateSize(state.info.sizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = onDownload, modifier = Modifier.fillMaxWidth()) {
                        Text("下载更新")
                    }
                    TextButton(onClick = onIgnore) { Text("忽略更新（48 小时）") }
                    Text(
                        text = "忽略后设置图标上的红点会隐藏 48 小时；出现更新的版本仍会提示。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onCheck) { Text("重新检查") }
                    TextButton(onClick = onOpenRelease) { Text("在浏览器查看") }
                }

                is UpdateState.Downloading -> {
                    Text("正在下载更新", style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "${(state.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                is UpdateState.Ready -> {
                    Text("下载完成", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (state.verified) "SHA-256 校验通过" else "未校验",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.verified) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                    Button(onClick = onInstall, modifier = Modifier.fillMaxWidth()) {
                        Text("立即安装")
                    }
                    Text(
                        text = "Android 会弹出系统安装确认",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onCheck) { Text("重新检查") }
                }

                is UpdateState.Failed -> {
                    Text("更新失败", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Button(onClick = onCheck, modifier = Modifier.fillMaxWidth()) {
                        Text("重试")
                    }
                    TextButton(onClick = onOpenRelease) { Text("在浏览器打开") }
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("关闭") }
        }
    }
}

private fun formatUpdateSize(bytes: Long): String = when {
    bytes <= 0 -> "未知大小"
    bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    else -> "${bytes / 1024} KB"
}

@Composable
private fun AboutRow(
    icon: ImageVector,
    title: String,
    value: String?,
    onClick: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.size(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        if (value != null) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (onClick != null) {
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun appVersionName(context: Context): String = runCatching {
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.PackageInfoFlags.of(0),
        )
    } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0)
    }
    info.versionName
}.getOrNull().orEmpty().ifBlank { "1.0.0" }

private const val AUTHOR = "PanSomeone"

private const val FEEDBACK_URL = "https://github.com/PanSomeone/OpeningSchool/issues"

private const val FEEDBACK_GROUP = "1126108304"


@Composable
private fun ThemeChoice(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        leadingIcon = {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
        },
        label = { Text(label) },
    )
}

@Composable
private fun NavLabelDialog(
    initial: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    val trimmed = value.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("重命名") },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { if (it.length <= MAX_NAV_LABEL) value = it },
                label = { Text("名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(trimmed) },
                enabled = trimmed.isNotBlank(),
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

private const val MAX_NAV_LABEL = 6

@Composable
private fun CampusAccountSection(
    store: CampusAccountStore,
    onChanged: () -> Unit,
) {
    val account by store.account.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var loginTab by remember { mutableStateOf(0) } // 0 = 学号密码, 1 = 手机验证码
    var studentId by remember(account.username) { mutableStateOf(account.username) }
    var password by remember(account.password) { mutableStateOf(account.password) }
    var casPhone by remember(account.phone) { mutableStateOf(account.phone) }
    var casSmsCode by remember { mutableStateOf("") }
    var casSmsCooldown by remember { mutableStateOf(0) }
    var showReloginForm by remember { mutableStateOf(false) }
    var smsCode by remember { mutableStateOf("") }
    var mfaSessionId by remember { mutableStateOf<String?>(null) }
    var mfaPhone by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(casSmsCooldown) {
        if (casSmsCooldown > 0) {
            delay(1_000)
            casSmsCooldown -= 1
        }
    }

    SectionTitle("华农统一账号")
    SettingsCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (account.isConfigured && !showReloginForm) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 10.dp),
                    ) {
                        Text(
                            text = account.displayName.ifBlank { account.username },
                            style = MaterialTheme.typography.titleSmall,
                        )
                        val authLabel = when {
                            account.portalToken.isNotBlank() && account.casTgc.isNotBlank() -> " · 已授权"
                            account.portalToken.isNotBlank() -> " · 已授权"
                            account.casTgc.isNotBlank() -> " · 验证码已授权"
                            else -> " · 待验证"
                        }
                        Text(
                            text = "学号 ${account.username}$authLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        enabled = !loading,
                        onClick = {
                            store.clear()
                            studentId = ""
                            password = ""
                            casPhone = ""
                            casSmsCode = ""
                            mfaSessionId = null
                            showReloginForm = false
                            statusText = "已退出校园账号"
                            onChanged()
                        },
                    ) {
                        Text("退出", color = MaterialTheme.colorScheme.error)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (account.password.isNotBlank()) {
                        Button(
                            enabled = !loading,
                            onClick = {
                                loading = true
                                statusText = "正在验证校园网登录..."
                                scope.launch {
                                    when (val res = store.loginAndVerify(account.username, account.password)) {
                                        is CampusLoginResult.Success -> {
                                            mfaSessionId = null
                                            statusText = "已刷新登录态（${res.displayName}）"
                                            onChanged()
                                        }
                                        is CampusLoginResult.MfaRequired -> {
                                            mfaSessionId = res.sessionId
                                            mfaPhone = res.phone
                                            statusText = "需短信验证（${res.phone}）"
                                        }
                                        is CampusLoginResult.Error -> {
                                            statusText = "刷新失败：${res.message}"
                                        }
                                    }
                                    loading = false
                                }
                            },
                        ) {
                            Text(if (loading) "验证中..." else "刷新登录态")
                        }
                    } else {
                        Button(
                            enabled = !loading,
                            onClick = {
                                loginTab = 1
                                showReloginForm = true
                            },
                        ) {
                            Text("验证码续签")
                        }
                    }
                    TextButton(
                        enabled = !loading,
                        onClick = {
                            loginTab = if (account.password.isNotBlank()) 1 else 0
                            showReloginForm = true
                        },
                    ) {
                        Text(if (account.password.isNotBlank()) "验证码登录" else "密码登录")
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = loginTab == 0,
                        onClick = { loginTab = 0; statusText = null },
                        label = { Text("学号密码") },
                    )
                    FilterChip(
                        selected = loginTab == 1,
                        onClick = { loginTab = 1; statusText = null },
                        label = { Text("手机验证码") },
                    )
                    if (showReloginForm) {
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { showReloginForm = false }) {
                            Text("取消")
                        }
                    }
                }

                if (loginTab == 0) {
                    OutlinedTextField(
                        value = studentId,
                        onValueChange = { studentId = it },
                        label = { Text("学号") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("统一身份认证密码") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !loading && studentId.isNotBlank() && password.isNotBlank(),
                            onClick = {
                                loading = true
                                statusText = "正在登录..."
                                scope.launch {
                                    when (val res = store.loginAndVerify(studentId, password)) {
                                        is CampusLoginResult.Success -> {
                                            mfaSessionId = null
                                            showReloginForm = false
                                            statusText = "登录成功：${res.displayName}"
                                            onChanged()
                                        }
                                        is CampusLoginResult.MfaRequired -> {
                                            mfaSessionId = res.sessionId
                                            mfaPhone = res.phone
                                            statusText = "触发短信验证（${res.phone}）"
                                        }
                                        is CampusLoginResult.Error -> {
                                            statusText = "登录失败：${res.message}"
                                        }
                                    }
                                    loading = false
                                }
                            },
                        ) {
                            Text(if (loading) "登录中..." else "登录")
                        }
                        TextButton(
                            enabled = !loading && studentId.isNotBlank() && password.isNotBlank(),
                            onClick = {
                                store.save(username = studentId, password = password)
                                showReloginForm = false
                                statusText = "已保存账号"
                                onChanged()
                            },
                        ) {
                            Text("仅保存")
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = casPhone,
                        onValueChange = { casPhone = it.filter(Char::isDigit).take(11) },
                        label = { Text("统一认证绑定手机号") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = casSmsCode,
                            onValueChange = { casSmsCode = it.filter(Char::isDigit).take(8) },
                            label = { Text("短信验证码") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            enabled = !loading && casPhone.length == 11 && casSmsCooldown == 0,
                            onClick = {
                                loading = true
                                statusText = "正在发送验证码..."
                                scope.launch {
                                    val r = store.sendCasSmsCode(casPhone)
                                    r.fold(
                                        onSuccess = { msg ->
                                            casSmsCooldown = 60
                                            statusText = msg
                                        },
                                        onFailure = { err ->
                                            statusText = "发送失败：${err.message}"
                                        },
                                    )
                                    loading = false
                                }
                            },
                        ) {
                            Text(if (casSmsCooldown > 0) "${casSmsCooldown}s" else "获取验证码")
                        }
                    }
                    Button(
                        enabled = !loading && casPhone.length == 11 && casSmsCode.isNotBlank(),
                        onClick = {
                            loading = true
                            statusText = "正在验证登录..."
                            scope.launch {
                                when (val res = store.loginWithCasSms(casPhone, casSmsCode)) {
                                    is CampusLoginResult.Success -> {
                                        casSmsCode = ""
                                        showReloginForm = false
                                        statusText = "登录成功：${res.displayName}"
                                        onChanged()
                                    }
                                    is CampusLoginResult.MfaRequired -> {
                                        statusText = "请重新输入验证码"
                                    }
                                    is CampusLoginResult.Error -> {
                                        statusText = "登录失败：${res.message}"
                                    }
                                }
                                loading = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (loading) "验证中..." else "验证码登录")
                    }
                }
            }

            if (mfaSessionId != null) {
                OutlinedTextField(
                    value = smsCode,
                    onValueChange = { smsCode = it },
                    label = { Text("短信验证码（$mfaPhone）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        enabled = !loading,
                        onClick = {
                            val sid = mfaSessionId ?: return@TextButton
                            loading = true
                            scope.launch {
                                val r = store.sendSmsCode(sid)
                                statusText = if (r.isSuccess) "验证码已发送" else "发送失败：${r.exceptionOrNull()?.message}"
                                loading = false
                            }
                        },
                    ) {
                        Text("发送验证码")
                    }
                    Button(
                        enabled = !loading && smsCode.isNotBlank(),
                        onClick = {
                            val sid = mfaSessionId ?: return@Button
                            loading = true
                            scope.launch {
                                when (val res = store.submitSmsCode(studentId, password, sid, smsCode)) {
                                    is CampusLoginResult.Success -> {
                                        mfaSessionId = null
                                        smsCode = ""
                                        statusText = "验证通过：${res.displayName}"
                                        onChanged()
                                    }
                                    is CampusLoginResult.MfaRequired -> statusText = "请重新输入验证码"
                                    is CampusLoginResult.Error -> statusText = "验证失败：${res.message}"
                                }
                                loading = false
                            }
                        },
                    ) {
                        Text("提交验证")
                    }
                }
            }

            if (!statusText.isNullOrBlank()) {
                Text(
                    text = statusText.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

private data class WidgetCatalogItem(
    val title: String,
    val size: String,
    val providerClassName: String,
)

private val DESKTOP_WIDGET_ITEMS = listOf(
    WidgetCatalogItem(
        title = "一键热水",
        size = "2×2",
        providerClassName = "com.openschedule.app.widget.HotWaterWidgetProvider",
    ),
    WidgetCatalogItem(
        title = "校园速览条",
        size = "4×1",
        providerClassName = "com.openschedule.app.widget.CampusBarWidgetProvider",
    ),
    WidgetCatalogItem(
        title = "考试倒计时",
        size = "2×1",
        providerClassName = "com.openschedule.app.widget.ExamCountdownWidgetProvider",
    ),
    WidgetCatalogItem(
        title = "左课表 + 右校园分栏",
        size = "4×2",
        providerClassName = "com.openschedule.app.widget.SplitDashboardWidgetProvider",
    ),
    WidgetCatalogItem(
        title = "下一节课",
        size = "2×1",
        providerClassName = "com.openschedule.app.widget.NextCourseWidgetProvider",
    ),
    WidgetCatalogItem(
        title = "今日紧凑课表",
        size = "2×2",
        providerClassName = "com.openschedule.app.widget.CompactTodayWidgetProvider",
    ),
    WidgetCatalogItem(
        title = "全天课表",
        size = "4×2",
        providerClassName = "com.openschedule.app.widget.FullDay4x2WidgetProvider",
    ),
    WidgetCatalogItem(
        title = "今明两日课表",
        size = "4×2",
        providerClassName = "com.openschedule.app.widget.TwoDayScheduleWidgetProvider",
    ),
    WidgetCatalogItem(
        title = "本周课表网格",
        size = "4×4",
        providerClassName = "com.openschedule.app.widget.WeeklyGridWidgetProvider",
    ),
    WidgetCatalogItem(
        title = "垂直全天课表",
        size = "4×4",
        providerClassName = "com.openschedule.app.widget.DailyListWidgetProvider",
    ),
    WidgetCatalogItem(
        title = "校园实时数据",
        size = "2×2",
        providerClassName = "com.openschedule.app.widget.CampusLiveWidgetProvider",
    ),
)

@Composable
private fun DesktopWidgetsSection() {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }

    SectionTitle("桌面小组件")
    SettingsCard {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("一键添加桌面小组件", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "共 ${DESKTOP_WIDGET_ITEMS.size} 种规格（含 4×2 左课表右校园分栏）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (expanded) {
                DESKTOP_WIDGET_ITEMS.forEachIndexed { index, item ->
                    if (index > 0) HorizontalDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                item.size,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = { requestPinDesktopWidget(context, item) },
                        ) {
                            Text("添加")
                        }
                    }
                }
            }
        }
    }
}

private fun requestPinDesktopWidget(context: Context, item: WidgetCatalogItem) {
    val manager = AppWidgetManager.getInstance(context)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.isRequestPinAppWidgetSupported) {
        val provider = ComponentName(context.packageName, item.providerClassName)
        val ok = manager.requestPinAppWidget(provider, null, null)
        if (!ok) {
            Toast.makeText(context, "请在系统桌面长按添加「${item.title}」", Toast.LENGTH_SHORT).show()
        }
    } else {
        Toast.makeText(context, "当前桌面不支持直接固定，请从系统小组件列表添加", Toast.LENGTH_SHORT).show()
    }
}
