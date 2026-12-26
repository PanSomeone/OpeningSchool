package com.openschedule.app

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import android.widget.Toast
import com.openschedule.app.widget.WidgetUpdater
import com.openschedule.core.data.Announcement
import com.openschedule.core.data.CampusAccountStore
import com.openschedule.core.data.InstalledModule
import com.openschedule.core.data.PluginModuleStore
import com.openschedule.core.data.NativePluginRuntime
import com.openschedule.core.data.PluginRuntime
import com.openschedule.core.data.SettingsStore
import com.openschedule.core.model.Course
import com.openschedule.core.model.MAX_NAV_SLOTS
import com.openschedule.core.model.NavSlot
import com.openschedule.core.model.Period
import com.openschedule.core.model.Timetable
import com.openschedule.core.model.TimetableExamDedup
import com.openschedule.core.plugin.PluginDestination
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import com.openschedule.core.ui.LiquidGlassSurface
import com.openschedule.core.ui.LiquidGlassTabBar
import com.openschedule.core.ui.LocalFloatingNavSpace
import com.openschedule.core.ui.LocalIsDarkTheme
import com.openschedule.core.ui.LocalWallpaperActive
import com.openschedule.core.ui.NativePluginView
import com.openschedule.core.ui.NativePluginWidgetView
import com.openschedule.core.ui.NavIcons
import com.openschedule.core.ui.PluginViewContent
import com.openschedule.core.ui.ScreenHeader
import com.openschedule.feature.home.HomeAppEntry
import com.openschedule.feature.home.HomeScreen
import com.openschedule.feature.home.HomeShortcut
import com.openschedule.feature.home.HomeViewModel
import com.openschedule.feature.home.HomeWidgetSpec
import com.openschedule.feature.plugins.BuiltInPluginUi
import com.openschedule.feature.plugins.PluginMarketViewModel
import com.openschedule.feature.plugins.PluginsScreen
import com.openschedule.feature.plugins.PluginsViewModel
import com.openschedule.feature.settings.AnnouncementDialog
import com.openschedule.feature.settings.SettingsScreen
import com.openschedule.feature.settings.SettingsViewModel
import com.openschedule.feature.settings.UpdateState
import com.openschedule.feature.settings.UpdateViewModel
import com.openschedule.feature.settings.WallpaperSettingsScreen
import com.openschedule.feature.timetable.TimetableScreen
import com.openschedule.feature.timetable.TimetableSettingsScreen
import com.openschedule.feature.timetable.TimetableViewModel
import com.openschedule.plugin.hotwater.HotWaterHomeWidget
import com.openschedule.plugin.hotwater.HotWaterScreen
import com.openschedule.plugin.hotwater.HotWaterSettingsScreen
import com.openschedule.plugin.scores.ScoresHomeWidget
import com.openschedule.plugin.scores.ScoresScreen
import com.openschedule.plugin.scores.ScoresSettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun AppShell(
    graph: AppGraph,
    requestedDestination: String? = null,
    onDestinationConsumed: () -> Unit = {},
) {
    val settings by graph.settingsStore.settings.collectAsStateWithLifecycle()
    val announcements by graph.announcementStore.announcements.collectAsStateWithLifecycle()
    val announcementReadIds by graph.announcementStore.readIds.collectAsStateWithLifecycle()
    val unreadAnnouncements = announcements.count { it.id !in announcementReadIds }
    var announcementToShow by remember { mutableStateOf<Announcement?>(null) }
    val context = LocalContext.current

    val updateViewModel = rememberedViewModel(UpdateViewModel::class.java, "update") {
        UpdateViewModel(context.applicationContext)
    }
    val autoMarketViewModel = rememberedViewModel(PluginMarketViewModel::class.java, "market_auto") {
        PluginMarketViewModel(
            context = context.applicationContext,
            moduleStore = graph.moduleStore,
            autoRefresh = false,
        )
    }
    LaunchedEffect(autoMarketViewModel) {
        autoMarketViewModel.onModulesChanged = {
            graph.nativePlugins.refresh()
            WidgetUpdater.refreshAll(context)
        }
    }
    val currentVersionCode = remember(context) { appVersionCode(context) }
    LaunchedEffect(settings.autoUpdatePlugins, currentVersionCode) {
        if (settings.autoUpdatePlugins) {
            autoMarketViewModel.autoUpgradeInstalledIfNeeded(
                currentVersionCode = currentVersionCode,
                enabled = true,
                onUpgraded = { upgraded ->
                    graph.nativePlugins.refresh()
                    WidgetUpdater.refreshAll(context)
                    Toast.makeText(
                        context,
                        "已自动更新 ${upgraded.size} 个插件",
                        Toast.LENGTH_SHORT,
                    ).show()
                },
            )
        }
    }
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()
    val ignoredVersion by updateViewModel.ignoredVersion.collectAsStateWithLifecycle()
    val ignoredUntil by updateViewModel.ignoredUntil.collectAsStateWithLifecycle()
    val availableUpdate = (updateState as? UpdateState.Available)?.info
    val showUpdateDot = availableUpdate != null &&
        (availableUpdate.version != ignoredVersion ||
            System.currentTimeMillis() >= ignoredUntil)
    var updateDialogDismissed by rememberSaveable(availableUpdate?.version) { mutableStateOf(false) }
    var autoUpdateDialogOpen by rememberSaveable { mutableStateOf(false) }
    var autoAnnouncementChecked by rememberSaveable { mutableStateOf(false) }
    var onboardingReplayOpen by rememberSaveable { mutableStateOf(false) }
    val showOnboarding = !settings.onboardingCompleted || onboardingReplayOpen

    LaunchedEffect(Unit) {
        graph.announcementStore.refresh()
        updateViewModel.autoCheck()
    }

    LaunchedEffect(showUpdateDot, updateDialogDismissed, showOnboarding) {
        if (!showOnboarding && showUpdateDot && !updateDialogDismissed) {
            autoUpdateDialogOpen = true
        }
    }

    LaunchedEffect(announcements, announcementReadIds, autoUpdateDialogOpen, showOnboarding) {
        if (!showOnboarding && !autoAnnouncementChecked && !autoUpdateDialogOpen && announcementToShow == null) {
            val unreadPinned = announcements.firstOrNull { it.pinned && it.id !in announcementReadIds }
            if (unreadPinned != null) {
                announcementToShow = unreadPinned
            }
            if (announcements.isNotEmpty()) {
                autoAnnouncementChecked = true
            }
        }
    }

    var selectedId by rememberSaveable { mutableStateOf("home") }
    var pluginSettingsId by rememberSaveable { mutableStateOf<String?>(null) }
    var wallpaperOpen by rememberSaveable { mutableStateOf(false) }
    var openModuleId by rememberSaveable { mutableStateOf<String?>(null) }
    var openNativeId by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(requestedDestination) {
        val target = requestedDestination?.trim().orEmpty()
        if (target.isNotBlank()) {
            selectedId = target
            pluginSettingsId = null
            wallpaperOpen = false
            openModuleId = null
            openNativeId = null
            onDestinationConsumed()
        }
    }

    // Host event bridge: register cleanly per composition lifecycle so Activity recreation never duplicates handlers.
    DisposableEffect(graph.nativePlugins, context) {
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val pendingAddOutcomes = mutableListOf<AddCourseOutcome>()
        var activeToast: Toast? = null
        val flushAddToast = Runnable {
            val batch = pendingAddOutcomes.toList()
            pendingAddOutcomes.clear()
            if (batch.isEmpty()) return@Runnable
            val message = if (batch.size == 1) {
                batch.first().message
            } else {
                val added = batch.count { it.action == TimetableExamDedup.Action.ADDED }
                val updated = batch.count { it.action == TimetableExamDedup.Action.UPDATED }
                val skipped = batch.count { it.action == TimetableExamDedup.Action.DUPLICATE }
                buildList {
                    if (added > 0) add("已加入 $added 项")
                    if (updated > 0) add("已更新 $updated 项")
                    if (skipped > 0) add("${skipped} 项已在课表中未重复添加")
                }.joinToString("，").ifBlank { batch.last().message }
            }
            activeToast?.cancel()
            activeToast = Toast.makeText(context, message, Toast.LENGTH_SHORT).also { it.show() }
        }

        val disposers = listOf(
            graph.nativePlugins.onPluginEvent(CampusAccountStore.EVENT_ADD_COURSE) { payloadJson ->
                val outcome = addCourseFromPlugin(payloadJson, graph.timetableStore)
                pendingAddOutcomes += outcome
                mainHandler.removeCallbacks(flushAddToast)
                mainHandler.postDelayed(flushAddToast, 90L)
                if (outcome.action == TimetableExamDedup.Action.ADDED ||
                    outcome.action == TimetableExamDedup.Action.UPDATED
                ) {
                    WidgetUpdater.refreshAll(context)
                }
            },
            graph.nativePlugins.onPluginEvent(CampusAccountStore.EVENT_MERGE_CALENDAR) { payloadJson ->
                val result = mergeCalendarIntoTimetable(payloadJson, graph.timetableStore)
                activeToast?.cancel()
                activeToast = Toast.makeText(context, result, Toast.LENGTH_LONG).also { it.show() }
                WidgetUpdater.refreshAll(context)
            },
            graph.nativePlugins.onPluginEvent(CampusAccountStore.EVENT_OPEN_SETTINGS) {
                openNativeId = null
                openModuleId = null
                pluginSettingsId = null
                wallpaperOpen = false
                selectedId = "settings"
            },
            graph.nativePlugins.onPluginEvent(CampusAccountStore.EVENT_SYNC_EXAMS) {
                kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch {
                    val res = graph.campusAccountStore.fetchExamsFromLion()
                    res.fold(
                        onSuccess = { arrJson ->
                            val count = runCatching { org.json.JSONArray(arrJson).length() }.getOrDefault(0)
                            graph.nativePlugins.emitHostEvent(CampusAccountStore.EVENT_EXAMS_UPDATED)
                            WidgetUpdater.refreshAll(context)
                            activeToast?.cancel()
                            activeToast = Toast.makeText(
                                context,
                                if (count > 0) "已同步 $count 门个人考试到校历" else "暂无待考科目，已同步个人考试数据",
                                Toast.LENGTH_SHORT,
                            ).also { it.show() }
                        },
                        onFailure = { err ->
                            activeToast?.cancel()
                            activeToast = Toast.makeText(
                                context,
                                err.message ?: "同步个人考试失败",
                                Toast.LENGTH_LONG,
                            ).also { it.show() }
                        },
                    )
                }
            },
            graph.nativePlugins.onPluginEvent(CampusAccountStore.EVENT_REMOVE_CALENDAR) { payloadJson ->
                val result = removeCalendarFromTimetable(payloadJson, graph.timetableStore)
                activeToast?.cancel()
                activeToast = Toast.makeText(context, result, Toast.LENGTH_SHORT).also { it.show() }
                WidgetUpdater.refreshAll(context)
            },
        )
        onDispose {
            mainHandler.removeCallbacks(flushAddToast)
            disposers.forEach { it() }
        }
    }

    LaunchedEffect(Unit) {
        graph.timetableStore.timetable.collect {
            graph.pluginRuntime.emitHostEvent("timetable.updated")
            graph.nativePlugins.emitHostEvent("timetable.updated")
            WidgetUpdater.refreshAll(context)
        }
    }

    val pluginStates by graph.pluginRuntime.states.collectAsStateWithLifecycle()
    val moduleWidgets by graph.pluginRuntime.homeWidgets.collectAsStateWithLifecycle()
    val nativePlugins by graph.nativePlugins.plugins.collectAsStateWithLifecycle()
    val installedModules by graph.moduleStore.modules.collectAsStateWithLifecycle()

    val homeViewModel = rememberedViewModel(HomeViewModel::class.java, "home") {
        HomeViewModel(graph.timetableStore, graph.weatherStore)
    }

    val moduleScreens by graph.pluginRuntime.screens.collectAsStateWithLifecycle()
    val openModuleScreen = openModuleId?.let { moduleScreens[it] }

    val openDestination: (String) -> Unit = { id ->
        selectedId = id
        pluginSettingsId = null
        wallpaperOpen = false
        openModuleId = null
        openNativeId = null
    }

    val homeShortcuts = listOf(
        HomeShortcut(
            id = "timetable",
            label = "课表",
            iconKey = "calendar",
            installed = "timetable" !in settings.disabledPlugins,
        ),
        HomeShortcut(
            id = "hotwater",
            label = "热水",
            iconKey = "water",
            installed = "hotwater" !in settings.disabledPlugins,
        ),
        HomeShortcut(
            id = "scores",
            label = "成绩",
            iconKey = "school",
            installed = "scores" !in settings.disabledPlugins,
        ),
        HomeShortcut(id = "plugins", label = "插件", iconKey = "extension", installed = true),
        HomeShortcut(id = "settings", label = "设置", iconKey = "settings", installed = true),
    )
    val externalHomeWidgets = listOf(
        HomeWidgetSpec(
            id = "hotwater",
            title = "热水",
            iconKey = "water",
            available = "hotwater" !in settings.disabledPlugins,
            content = { modifier ->
                HotWaterHomeWidget(
                    modifier = modifier,
                    onOpen = { openDestination("hotwater") },
                )
            },
        ),
        HomeWidgetSpec(
            id = "scores",
            title = "GPA",
            iconKey = "school",
            available = "scores" !in settings.disabledPlugins,
            content = { modifier ->
                ScoresHomeWidget(
                    modifier = modifier,
                    onOpen = { openDestination("scores") },
                )
            },
        ),
    ) + moduleWidgets.map { widget ->
        HomeWidgetSpec(
            id = widget.widgetId,
            title = widget.spec.title.ifBlank { "插件组件" },
            iconKey = widget.spec.iconKey,
            available = pluginStates[widget.pluginId]?.status == PluginRuntime.Status.Active,
            content = { modifier ->
                PluginViewContent(
                    node = widget.spec.view,
                    onAction = { action ->
                        graph.pluginRuntime.dispatchAction(widget.pluginId, action)
                    },
                    modifier = modifier,
                )
            },
        )
    } + nativePlugins
        .filter { it.status == NativePluginRuntime.Status.Active }
        .flatMap { plugin ->
            plugin.widgets.map { widget ->
                HomeWidgetSpec(
                    id = plugin.widgetType(widget.id),
                    title = widget.title,
                    iconKey = widget.iconKey,
                    available = true,
                    content = { modifier ->
                        NativePluginWidgetView(
                            factory = {
                                graph.nativePlugins.createWidgetView(
                                    plugin.id,
                                    widget.id,
                                    context,
                                )
                            },
                            modifier = modifier.clickable { openNativeId = plugin.id },
                        )
                    },
                )
            }
        }

    val homeApps = buildList {
        if ("timetable" !in settings.disabledPlugins) {
            add(HomeAppEntry("timetable", "课程表", "周课表与导入", "calendar", 0xFF1F5EFF))
        }
        if ("hotwater" !in settings.disabledPlugins) {
            add(HomeAppEntry("hotwater", "热水", "宿舍热水控制", "water", 0xFF0284C7))
        }
        if ("scores" !in settings.disabledPlugins) {
            add(HomeAppEntry("scores", "成绩", "GPA 与体测", "school", 0xFF7C3AED))
        }
        nativePlugins.filter { it.status == NativePluginRuntime.Status.Active }.forEach { plugin ->
            val accent = when {
                plugin.id.contains("mobility") -> 0xFF0D9488
                plugin.id.contains("utilities") -> 0xFFEA580C
                plugin.id.contains("health") -> 0xFF16A34A
                plugin.id.contains("calendar") -> 0xFF1F5EFF
                plugin.id.contains("exams") -> 0xFFDC2626
                plugin.id.contains("venues") -> 0xFF0284C7
                plugin.id.contains("library") -> 0xFF7C3AED
                plugin.id.contains("freeroom") -> 0xFF0E7C66
                plugin.id.contains("affairs") -> 0xFFD97706
                else -> 0xFF1F5EFF
            }
            add(
                HomeAppEntry(
                    id = "native:${plugin.id}",
                    title = plugin.label,
                    subtitle = plugin.screens.firstOrNull()?.title ?: "校园插件",
                    iconKey = plugin.iconKey,
                    accentHex = accent,
                    isPlugin = true,
                ),
            )
        }
        moduleScreens.keys.forEach { modId ->
            val spec = moduleScreens[modId]
            add(
                HomeAppEntry(
                    id = "mod:$modId",
                    title = spec?.screen?.title?.ifBlank { modId } ?: modId,
                    subtitle = "扩展模块",
                    iconKey = "extension",
                    accentHex = 0xFF4F46E5,
                    isPlugin = true,
                ),
            )
        }
        add(HomeAppEntry("plugins", "插件", "市场与管理", "extension", 0xFF0F766E))
        add(HomeAppEntry("settings", "设置", "账号与外观", "settings", 0xFF475569))
    }

    val destinations = listOf(
        PluginDestination(
            id = "home",
            label = "主页",
            iconKey = "home",
            defaultOrder = 0,
            content = {
                HomeScreen(
                    viewModel = homeViewModel,
                    layout = settings.homeLayout,
                    onLayoutChange = { layout ->
                        graph.settingsStore.update { it.copy(homeLayout = layout) }
                    },
                    externalWidgets = externalHomeWidgets,
                    shortcuts = homeShortcuts,
                    timetableEnabled = "timetable" !in settings.disabledPlugins,
                    onOpen = openDestination,
                    unreadAnnouncements = unreadAnnouncements,
                    onOpenAnnouncements = {
                        announcementToShow = announcements.firstOrNull {
                            it.id !in announcementReadIds
                        }
                    },
                    homeStyle = settings.homeStyle,
                    onHomeStyleChange = { style ->
                        graph.settingsStore.update { it.copy(homeStyle = style) }
                    },
                    allApps = homeApps,
                    onOpenApp = { key ->
                        when {
                            key.startsWith("native:") -> {
                                if (settings.nav.any { it.id == key && it.visible }) {
                                    openDestination(key)
                                } else {
                                    openModuleId = null
                                    pluginSettingsId = null
                                    wallpaperOpen = false
                                    openNativeId = key.removePrefix("native:")
                                }
                            }
                            key.startsWith("mod:") -> {
                                if (settings.nav.any { it.id == key && it.visible }) {
                                    openDestination(key)
                                } else {
                                    openNativeId = null
                                    pluginSettingsId = null
                                    wallpaperOpen = false
                                    openModuleId = key.removePrefix("mod:")
                                }
                            }
                            else -> openDestination(key)
                        }
                    },
                )
            },
        ),
        PluginDestination(
            id = "timetable",
            label = "课表",
            iconKey = "calendar",
            defaultOrder = 1,
            pluginId = "timetable",
            content = {
                val viewModel = rememberedViewModel(TimetableViewModel::class.java, "timetable") {
                    TimetableViewModel(
                        timetableStore = graph.timetableStore,
                        settingsStore = graph.settingsStore,
                        builtInImporters = graph.builtInImporters,
                        externalAdapters = graph.externalAdapters,
                        moduleStore = graph.moduleStore,
                        campusAccountStore = graph.campusAccountStore,
                    )
                }
                TimetableScreen(
                    viewModel = viewModel,
                    onOpenSettings = { pluginSettingsId = "timetable" },
                    onOpenAccountSettings = { openDestination("settings") },
                )
            },
        ),
        PluginDestination(
            id = "hotwater",
            label = "热水",
            iconKey = "water",
            defaultOrder = 2,
            pluginId = "hotwater",
            content = { HotWaterScreen() },
        ),
        PluginDestination(
            id = "scores",
            label = "成绩",
            iconKey = "school",
            defaultOrder = 5,
            visibleByDefault = false,
            pluginId = "scores",
            content = {
                ScoresScreen(
                    campusAccountStore = graph.campusAccountStore,
                    onOpenSettings = { selectedId = "settings" },
                )
            },
        ),
        PluginDestination(
            id = "plugins",
            label = "插件",
            iconKey = "extension",
            defaultOrder = 3,
            content = {
                val viewModel = rememberedViewModel(PluginsViewModel::class.java, "plugins") {
                    PluginsViewModel(graph.builtInImporters, graph.externalAdapters)
                }
                PluginsRoute(
                    viewModel = viewModel,
                    settingsStore = graph.settingsStore,
                    moduleStore = graph.moduleStore,
                    pluginStates = pluginStates,
                    onOpenPlugin = { id ->
                        selectedId = id
                        pluginSettingsId = null
                        wallpaperOpen = false
                        openModuleId = null
                    },
                    onOpenModule = { id ->
                        val destId = "mod:$id"
                        if (settings.nav.any { it.id == destId && it.visible }) {
                            openDestination(destId)
                        } else {
                            openModuleId = id
                        }
                    },
                    onCanOpenModule = { id -> moduleScreens.containsKey(id) },
                    nativePlugins = nativePlugins,
                    onToggleNative = { id, enabled ->
                        graph.nativePlugins.setEnabled(id, enabled)
                        if (!enabled) {
                            val destId = "native:$id"
                            graph.settingsStore.update { current ->
                                current.copy(
                                    nav = current.nav.map { slot ->
                                        if (slot.id == destId) slot.copy(visible = false) else slot
                                    },
                                )
                            }
                        }
                    },
                    onOpenNative = { id ->
                        val destId = "native:$id"
                        if (settings.nav.any { it.id == destId && it.visible }) {
                            openDestination(destId)
                        } else {
                            openNativeId = id
                        }
                    },
                    onRefreshNative = { graph.nativePlugins.refresh() },
                    onOpenPluginSettings = { pluginSettingsId = it },
                    onOpenSettings = {
                        selectedId = "settings"
                        pluginSettingsId = null
                    },
                )
            },
        ),
        PluginDestination(
            id = "settings",
            label = "设置",
            iconKey = "settings",
            defaultOrder = 4,
            content = {
                val viewModel = rememberedViewModel(SettingsViewModel::class.java, "settings") {
                    SettingsViewModel(graph.settingsStore)
                }
                val activeDynamicIds = buildSet {
                    nativePlugins
                        .filter { it.status == NativePluginRuntime.Status.Active && it.screens.isNotEmpty() }
                        .forEach { add("native:${it.id}") }
                    moduleScreens.keys.forEach { add("mod:$it") }
                }
                val inactiveDynamicNavIds = settings.nav
                    .map { it.id }
                    .filter { (it.startsWith("native:") || it.startsWith("mod:")) && it !in activeDynamicIds }
                SettingsScreen(
                    viewModel = viewModel,
                    hiddenPluginIds = settings.disabledPlugins + inactiveDynamicNavIds,
                    announcementStore = graph.announcementStore,
                    updateViewModel = updateViewModel,
                    campusAccountStore = graph.campusAccountStore,
                    onCampusAccountChanged = {
                        graph.nativePlugins.emitHostEvent(CampusAccountStore.EVENT_ACCOUNT_UPDATED)
                    },
                    onReplayOnboarding = { onboardingReplayOpen = true },
                )
            },
        ),
    ) + nativePlugins
        .filter { it.status == NativePluginRuntime.Status.Active && it.screens.isNotEmpty() }
        .mapIndexed { idx, plugin ->
            val destId = "native:${plugin.id}"
            PluginDestination(
                id = destId,
                label = defaultPluginNavLabel(plugin.id, plugin.label),
                iconKey = plugin.iconKey.ifBlank { "extension" },
                defaultOrder = 10 + idx,
                visibleByDefault = false,
                pluginId = destId,
                content = {
                    NativePluginScreen(
                        plugin = plugin,
                        onCreateView = { screenId ->
                            graph.nativePlugins.createScreenView(
                                plugin.id,
                                screenId,
                                context,
                            )
                        },
                        onRetry = { graph.nativePlugins.refresh() },
                        onBack = null,
                    )
                },
            )
        } + moduleScreens.entries
        .sortedBy { it.key }
        .mapIndexed { idx, (modId, modScreen) ->
            val destId = "mod:$modId"
            PluginDestination(
                id = destId,
                label = modScreen.screen.title.ifBlank { modId }.take(6),
                iconKey = "extension",
                defaultOrder = 100 + idx,
                visibleByDefault = false,
                pluginId = destId,
                content = {
                    ModuleScreen(
                        pluginId = modId,
                        screen = modScreen.screen,
                        onAction = { action ->
                            graph.pluginRuntime.dispatchAction(modId, action)
                        },
                        onBack = null,
                    )
                },
            )
        }

    // Merges built-in and installed plugin destinations into the saved nav, preserving
    // user order/visibility/labels/icons across app restarts and plugin updates.
    val installedModuleIds = remember(installedModules, nativePlugins) {
        buildSet {
            installedModules.forEach { add(it.manifest.id) }
            nativePlugins.forEach { add(it.id) }
        }
    }
    val destinationIds = destinations.map { it.id }
    LaunchedEffect(destinationIds, installedModuleIds) {
        graph.settingsStore.update { current ->
            val saved = current.nav.associateBy { it.id }
            val activeById = destinations.associateBy { it.id }
            val retainedSaved = current.nav.filter { slot ->
                when {
                    slot.id in activeById -> true
                    slot.id.startsWith("native:") -> slot.id.removePrefix("native:") in installedModuleIds
                    slot.id.startsWith("mod:") -> slot.id.removePrefix("mod:") in installedModuleIds
                    else -> false
                }
            }
            val retainedIds = retainedSaved.mapTo(mutableSetOf()) { it.id }
            val nextOrderBase = (retainedSaved.maxOfOrNull { it.order } ?: -1) + 1
            val newlyAdded = destinations
                .filter { it.id !in retainedIds }
                .mapIndexed { idx, destination ->
                    saved[destination.id] ?: NavSlot(
                        id = destination.id,
                        label = destination.label,
                        visible = destination.visibleByDefault,
                        order = if (retainedSaved.isEmpty()) destination.defaultOrder else nextOrderBase + idx,
                        iconKey = destination.iconKey,
                    )
                }
            val merged = (retainedSaved + newlyAdded)
                .sortedBy { it.order }
                .mapIndexed { index, slot ->
                    val normalized = slot.copy(order = index)
                    if (normalized.id == "settings") normalized.copy(visible = true) else normalized
                }

            if (merged == current.nav) current else current.copy(nav = merged)
        }
    }

    val enabledDestinations = destinations.filter { destination ->
        destination.pluginId == null || destination.pluginId !in settings.disabledPlugins
    }
    val visibleSlots = settings.nav
        .sortedBy { it.order }
        .filter { slot -> slot.visible && enabledDestinations.any { it.id == slot.id } }
        .take(MAX_NAV_SLOTS)
    val navSlots = if (visibleSlots.any { it.id == "settings" }) {
        visibleSlots
    } else {
        // Settings is the app's way back to every toggle; never let it disappear.
        val settingsSlot = settings.nav.firstOrNull { it.id == "settings" }
            ?.copy(visible = true)
            ?: NavSlot(id = "settings", label = "设置", iconKey = "settings")
        if (visibleSlots.size >= MAX_NAV_SLOTS) {
            visibleSlots.dropLast(1) + settingsSlot
        } else {
            visibleSlots + settingsSlot
        }
    }

    val selectedDestination = destinations.firstOrNull { it.id == selectedId }
    val selectedAvailable = selectedDestination != null &&
        (selectedDestination.pluginId == null || selectedDestination.pluginId !in settings.disabledPlugins)
    val active = if (selectedAvailable) {
        selectedDestination!!
    } else {
        destinations.firstOrNull { it.id == navSlots.first().id } ?: destinations.first()
    }

    BackHandler(enabled = pluginSettingsId != null) {
        pluginSettingsId = null
    }
    BackHandler(enabled = openModuleId != null) {
        openModuleId = null
    }
    BackHandler(enabled = openNativeId != null) {
        openNativeId = null
    }
    BackHandler(
        enabled = pluginSettingsId == null &&
            navSlots.none { it.id == active.id } &&
            active.id != "home",
    ) {
        selectedId = "home"
    }
    BackHandler(enabled = wallpaperOpen) {
        wallpaperOpen = false
    }

    val wallpaperFile = remember(active.id, settings.appWallpaper, settings.pageWallpapers, context) {
        val pageWallpaper = settings.pageWallpapers[active.id]
        val appWallpaper = settings.appWallpaper
        listOfNotNull(pageWallpaper, appWallpaper).firstOrNull { fileName ->
            File(context.filesDir, fileName).exists()
        }
    }

    CompositionLocalProvider(
        LocalFloatingNavSpace provides 92.dp,
        LocalWallpaperActive provides (wallpaperFile != null),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            WallpaperBackground(wallpaperFile)
            CompositionLocalProvider(
                LocalContentColor provides MaterialTheme.colorScheme.onBackground,
            ) {
            Scaffold(
                containerColor = Color.Transparent,
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    when {
                        openNativeId != null -> {
                            val plugin = nativePlugins.firstOrNull { it.id == openNativeId }
                            NativePluginScreen(
                                plugin = plugin,
                                onCreateView = { screenId ->
                                    graph.nativePlugins.createScreenView(
                                        openNativeId!!,
                                        screenId,
                                        context,
                                    )
                                },
                                onRetry = { graph.nativePlugins.refresh() },
                                onBack = {
                                    openNativeId = null
                                    WidgetUpdater.refreshAll(context)
                                },
                            )
                        }

                        openModuleId != null -> {
                            ModuleScreen(
                                pluginId = openModuleId!!,
                                screen = openModuleScreen?.screen,
                                onAction = { action ->
                                    graph.pluginRuntime.dispatchAction(openModuleId!!, action)
                                },
                                onBack = { openModuleId = null },
                            )
                        }

                        wallpaperOpen -> {
                            val viewModel = rememberedViewModel(
                                SettingsViewModel::class.java,
                                "settings",
                            ) { SettingsViewModel(graph.settingsStore) }
                            WallpaperSettingsScreen(
                                viewModel = viewModel,
                                hiddenPluginIds = settings.disabledPlugins,
                                onBack = { wallpaperOpen = false },
                            )
                        }

                        pluginSettingsId == "timetable" -> {
                            val viewModel = rememberedViewModel(
                                TimetableViewModel::class.java,
                                "timetable",
                            ) {
                                TimetableViewModel(
                                    timetableStore = graph.timetableStore,
                                    settingsStore = graph.settingsStore,
                                    builtInImporters = graph.builtInImporters,
                                    externalAdapters = graph.externalAdapters,
                                    moduleStore = graph.moduleStore,
                                    campusAccountStore = graph.campusAccountStore,
                                )
                            }
                            TimetableSettingsScreen(
                                viewModel = viewModel,
                                onBack = { pluginSettingsId = null },
                                onOpenWallpaper = { wallpaperOpen = true },
                            )
                        }

                        pluginSettingsId == "hotwater" ->
                            HotWaterSettingsScreen(onBack = { pluginSettingsId = null })

                        pluginSettingsId == "scores" ->
                            ScoresSettingsScreen(onBack = { pluginSettingsId = null })
                        else -> active.content()
                    }
                }
            }

            FloatingNav(
                slots = navSlots,
                destinations = destinations,
                activeId = active.id,
                opacity = settings.navOpacity,
                badgedIds = if (showUpdateDot) setOf("settings") else emptySet(),
                onSelect = { id ->
                    if (openNativeId != null || active.id.startsWith("native:")) {
                        WidgetUpdater.refreshAll(context)
                    }
                    openDestination(id)
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 10.dp),
            )
            }

            if (showOnboarding) {
                val onboardingMarketVm = rememberedViewModel(
                    PluginMarketViewModel::class.java,
                    "onboarding_market",
                ) {
                    PluginMarketViewModel(context.applicationContext, graph.moduleStore)
                }
                LaunchedEffect(onboardingMarketVm) {
                    onboardingMarketVm.onModulesChanged = {
                        graph.nativePlugins.refresh()
                        WidgetUpdater.refreshAll(context)
                    }
                    onboardingMarketVm.refreshInstalled()
                }
                OnboardingScreen(
                    campusAccountStore = graph.campusAccountStore,
                    marketViewModel = onboardingMarketVm,
                    onCampusAccountChanged = {
                        graph.nativePlugins.emitHostEvent(CampusAccountStore.EVENT_ACCOUNT_UPDATED)
                    },
                    onFinish = {
                        onboardingReplayOpen = false
                        if (!settings.onboardingCompleted) {
                            graph.settingsStore.update { it.copy(onboardingCompleted = true) }
                        }
                        graph.nativePlugins.refresh()
                        WidgetUpdater.refreshAll(context)
                    },
                )
            }
        }
    }

    if (autoUpdateDialogOpen) {
        AutoUpdatePromptDialog(
            state = updateState,
            currentVersion = updateViewModel.currentVersion,
            onDownload = updateViewModel::download,
            onInstall = {
                if (!updateViewModel.install()) {
                    Toast.makeText(context, "无法启动安装器，请允许安装未知应用", Toast.LENGTH_SHORT).show()
                }
            },
            onIgnore = {
                updateViewModel.ignoreCurrentUpdate()
                autoUpdateDialogOpen = false
                updateDialogDismissed = true
            },
            onDismiss = {
                autoUpdateDialogOpen = false
                updateDialogDismissed = true
            },
        )
    }

    announcementToShow?.let { announcement ->
        AnnouncementDialog(
            announcement = announcement,
            onDismiss = {
                graph.announcementStore.markRead(announcement.id)
                announcementToShow = null
            },
        )
    }
}

@Composable
private fun AutoUpdatePromptDialog(
    state: UpdateState,
    currentVersion: String,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onIgnore: () -> Unit,
    onDismiss: () -> Unit,
) {
    when (state) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("发现新版本 ${state.info.version}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "当前版本 v$currentVersion",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.info.notes.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Text(
                                text = state.info.notes,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = onDownload) { Text("立即下载") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onIgnore) { Text("48h 忽略") }
                    TextButton(onClick = onDismiss) { Text("稍后") }
                }
            },
        )

        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("正在下载更新") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "已完成 ${(state.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("后台下载") }
            },
        )

        is UpdateState.Ready -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("更新包已就绪") },
            text = {
                Text(
                    if (state.verified) "已完成 SHA-256 校验，可立即安装 ${state.info.version}。" else "已下载 ${state.info.version}。",
                )
            },
            confirmButton = {
                Button(onClick = onInstall) { Text("立即安装") }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("稍后") }
            },
        )

        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("下载失败") },
            text = { Text(state.message) },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text("关闭") }
            },
        )

        else -> Unit
    }
}

@Composable
private fun NativePluginScreen(
    plugin: NativePluginRuntime.PluginInfo?,
    onCreateView: (String) -> android.view.View?,
    onRetry: () -> Unit,
    onBack: (() -> Unit)?,
) {
    val screens = plugin?.screens.orEmpty()
    var selected by rememberSaveable(plugin?.id) { mutableStateOf(0) }
    val index = selected.coerceIn(0, (screens.size - 1).coerceAtLeast(0))

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = plugin?.label ?: "原生插件",
            leading = onBack?.let { back ->
                {
                    IconButton(onClick = back) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            },
        )
        if (screens.size > 1) {
            LiquidGlassTabBar(
                titles = screens.map { it.title },
                selectedIndex = index,
                onSelect = { selected = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = LocalFloatingNavSpace.current + 24.dp),
        ) {
            if (screens.isEmpty()) {
                Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = when (plugin?.status) {
                                null -> "插件不存在"
                                NativePluginRuntime.Status.Active -> "该插件没有注册页面"
                                NativePluginRuntime.Status.Disabled -> "插件已停用"
                                NativePluginRuntime.Status.Incompatible -> "插件与当前应用版本不兼容"
                                NativePluginRuntime.Status.Error -> "插件加载失败"
                            },
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (plugin != null) {
                            if (plugin.message.isNotBlank()) {
                                Text(
                                    text = plugin.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                            Text(
                                text = "${plugin.id} · v${plugin.version} · 来源：${plugin.sourceLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        Text(
                            text = "可在上一页用开关停用/启用，或从插件市场重新下载。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                        if (plugin?.status == NativePluginRuntime.Status.Error) {
                            Button(
                                onClick = onRetry,
                                modifier = Modifier.padding(top = 10.dp),
                            ) {
                                Text("重试加载")
                            }
                        }
                    }
                }
            } else {
                // Keyed on plugin + screen id so switching tabs or plugins rebuilds a fresh view.
                androidx.compose.runtime.key(plugin?.id, screens[index].id) {
                    NativePluginView(
                        factory = { onCreateView(screens[index].id) },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun ModuleScreen(
    pluginId: String,
    screen: com.openschedule.core.plugin.PluginScreen?,
    onAction: (String) -> Unit,
    onBack: (() -> Unit)?,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = screen?.title?.ifBlank { null } ?: "插件页面",
            leading = onBack?.let { back ->
                {
                    IconButton(onClick = back) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                }
            },
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = LocalFloatingNavSpace.current + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (screen == null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "「$pluginId」没有提供页面。模块需要在运行时调用 ctx.ui.screen({...})。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                PluginViewContent(node = screen.view, onAction = onAction)
            }
        }
    }
}

@Composable
private fun PluginsRoute(
    viewModel: PluginsViewModel,
    settingsStore: SettingsStore,
    moduleStore: PluginModuleStore,
    pluginStates: Map<String, PluginRuntime.PluginState>,
    onOpenPlugin: (String) -> Unit,
    onOpenPluginSettings: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenModule: (String) -> Unit,
    onCanOpenModule: (String) -> Boolean,
    nativePlugins: List<NativePluginRuntime.PluginInfo>,
    onToggleNative: (String, Boolean) -> Unit,
    onOpenNative: (String) -> Unit,
    onRefreshNative: () -> Unit,
) {
    val settings by settingsStore.settings.collectAsStateWithLifecycle()
    val modules by moduleStore.modules.collectAsStateWithLifecycle()
    val catalog = listOf(
        Triple("timetable", "课程表", "课表、作息与导入") to "calendar",
        Triple("hotwater", "热水", "宿舍热水控制") to "water",
        Triple("scores", "成绩", "GPA 与体测算分") to "school",
    )
    val plugins = catalog.map { (info, iconKey) ->
        val (id, name, description) = info
        BuiltInPluginUi(
            id = id,
            name = name,
            description = description,
            iconKey = iconKey,
            installed = id !in settings.disabledPlugins,
            inNav = settings.nav.any { it.id == id && it.visible },
            hasSettings = true,
        )
    }

    PluginsScreen(
        viewModel = viewModel,
        plugins = plugins,
        moduleStore = moduleStore,
        modules = modules,
        moduleStates = pluginStates,
        onInstall = { id ->
            settingsStore.update { it.copy(disabledPlugins = it.disabledPlugins - id) }
        },
        onUninstall = { id ->
            settingsStore.update { current ->
                current.copy(
                    disabledPlugins = current.disabledPlugins + id,
                    nav = current.nav.map { slot ->
                        if (slot.id == id) slot.copy(visible = false) else slot
                    },
                )
            }
        },
        onOpenPlugin = onOpenPlugin,
        onOpenPluginSettings = onOpenPluginSettings,
        onOpenSettings = onOpenSettings,
        canOpenModule = onCanOpenModule,
        onOpenModule = onOpenModule,
        nativePlugins = nativePlugins,
        onToggleNative = onToggleNative,
        onOpenNative = onOpenNative,
        onRefreshNative = onRefreshNative,
    )
}

@Composable
private fun WallpaperBackground(fileName: String?) {
    val context = LocalContext.current
    val dark = LocalIsDarkTheme.current
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(fileName) {
        if (fileName == null) {
            frame = null
        } else {
            val loaded = withContext(Dispatchers.IO) {
                WallpaperCache.load(context, fileName)
            }
            if (loaded != null) frame = loaded
        }
    }

    Crossfade(
        targetState = frame,
        animationSpec = tween(durationMillis = 280),
        label = "wallpaper",
        modifier = Modifier.fillMaxSize(),
    ) { image ->
        if (image == null) {
            Box(Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize()) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            if (dark) {
                                Color.Black.copy(alpha = 0.34f)
                            } else {
                                Color.White.copy(alpha = 0.18f)
                            },
                        ),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(180.dp)
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.78f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
            }
        }
    }
}

private object WallpaperCache {
    private val cache = object : LruCache<String, ImageBitmap>(3) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = 1
    }

    fun load(context: Context, fileName: String): ImageBitmap? {
        cache.get(fileName)?.let { return it }
        val file = File(context.filesDir, fileName)
        if (!file.isFile) return null
        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
            ?.asImageBitmap()
            ?: return null
        cache.put(fileName, bitmap)
        return bitmap
    }
}

@Composable
private fun FloatingNav(
    slots: List<NavSlot>,
    destinations: List<PluginDestination>,
    activeId: String,
    opacity: Float,
    badgedIds: Set<String> = emptySet(),
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val itemWidth = 64.dp
    val itemGap = 4.dp
    val selectedIndex = slots.indexOfFirst { it.id == activeId }
    val targetOffset = if (selectedIndex >= 0) {
        (itemWidth + itemGap) * selectedIndex.toFloat()
    } else {
        0.dp
    }
    val highlightOffset by animateDpAsState(
        targetValue = targetOffset,
        animationSpec = spring(
            dampingRatio = 0.86f,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "navHighlight",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        LiquidGlassSurface(
            cornerRadius = 30.dp,
            alpha = opacity.coerceIn(0.58f, 0.94f),
            shadowElevation = 12.dp,
        ) {
            Box(modifier = Modifier.padding(6.dp)) {
                if (selectedIndex >= 0) {
                    Box(
                        modifier = Modifier
                            .offset(x = highlightOffset)
                            .width(itemWidth)
                            .height(56.dp)
                            .background(
                                MaterialTheme.colorScheme.primaryContainer,
                                RoundedCornerShape(24.dp),
                            ),
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(itemGap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    slots.forEach { slot ->
                        val destination = destinations.firstOrNull { it.id == slot.id }
                            ?: return@forEach
                        val selected = slot.id == activeId
                        val contentColor by animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            animationSpec = tween(durationMillis = 260),
                            label = "navContent",
                        )
                        val interactionSource = remember { MutableInteractionSource() }
                        Column(
                            modifier = Modifier
                                .width(itemWidth)
                                .height(56.dp)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                ) { onSelect(slot.id) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box {
                                Icon(
                                    imageVector = NavIcons.icon(
                                        slot.iconKey.ifBlank { destination.iconKey },
                                    ),
                                    contentDescription = buildString {
                                        append(slot.label.ifBlank { destination.label })
                                        if (slot.id in badgedIds) append("，有可用更新")
                                    },
                                    tint = contentColor,
                                    modifier = Modifier.size(22.dp),
                                )
                                if (slot.id in badgedIds) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .offset(x = 3.dp, y = (-2).dp)
                                            .size(7.dp)
                                            .background(
                                                MaterialTheme.colorScheme.error,
                                                CircleShape,
                                            )
                                            .border(
                                                1.dp,
                                                MaterialTheme.colorScheme.surface,
                                                CircleShape,
                                            ),
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = slot.label.ifBlank { destination.label },
                                fontSize = 9.sp,
                                lineHeight = 10.sp,
                                textAlign = TextAlign.Center,
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T : ViewModel> rememberedViewModel(modelClass: Class<T>, key: String, create: () -> T): T {
    val factory = remember(key) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = create() as VM
        }
    }
    return viewModel(modelClass = modelClass, key = key, factory = factory)
}

private fun defaultPluginNavLabel(pluginId: String, fullLabel: String): String = when (pluginId) {
    "hzau.health" -> "健康云"
    "hzau.utilities" -> "水电网"
    "hzau.mobility" -> "出行充电"
    "hzau.calendar" -> "校历"
    "hzau.exams" -> "考试成绩"
    "hzau.venues" -> "智慧场馆"
    "hzau.library" -> "图书馆"
    "hzau.freeroom" -> "空教室"
    "hzau.affairs" -> "生活指南"
    else -> fullLabel.trim().take(6).ifBlank { pluginId }
}

private fun appVersionCode(context: Context): Long = runCatching {
    val info = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageInfo(
            context.packageName,
            android.content.pm.PackageManager.PackageInfoFlags.of(0),
        )
    } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0)
    }
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
        info.longVersionCode
    } else {
        @Suppress("DEPRECATION")
        info.versionCode.toLong()
    }
}.getOrDefault(0L)

private data class AddCourseOutcome(
    val action: TimetableExamDedup.Action?,
    val message: String,
)

private fun addCourseFromPlugin(
    payloadJson: String,
    store: com.openschedule.core.data.TimetableStore,
): AddCourseOutcome {
    val obj = runCatching { JSONObject(payloadJson) }.getOrNull()
        ?: return AddCourseOutcome(null, "无效的日程数据")
    val incomingName = obj.optString("name").trim()
    if (incomingName.isBlank()) return AddCourseOutcome(null, "缺少日程名称")
    val dateStr = obj.optString("date").trim()
    val startStr = obj.optString("startTime").trim()
    val endStr = obj.optString("endTime").trim()
    val location = obj.optString("location").trim()
    val teacher = obj.optString("teacher").trim()
    val rawNote = obj.optString("note").trim()

    val isExam = TimetableExamDedup.isExamEntry(incomingName, teacher, rawNote)
    val rawName = if (isExam) {
        TimetableExamDedup.canonicalExamName(incomingName)
    } else {
        incomingName
    }
    val note = if (isExam && dateStr.isNotBlank() && !rawNote.contains(dateStr)) {
        if (rawNote.isBlank()) "考试日期 $dateStr" else "$rawNote · $dateStr"
    } else {
        rawNote
    }

    val timetable = store.active
    val examDate = runCatching { LocalDate.parse(dateStr) }.getOrNull()
    val day = examDate?.dayOfWeek?.value ?: 1
    var targetTotalWeeks = timetable.totalWeeks
    val weeks = if (examDate != null && timetable.semesterStart.isNotBlank()) {
        val semStart = runCatching { LocalDate.parse(timetable.semesterStart) }.getOrNull()
        if (semStart != null && !examDate.isBefore(semStart)) {
            val w = (ChronoUnit.DAYS.between(semStart, examDate) / 7).toInt() + 1
            if (w in 1..30) {
                if (w > targetTotalWeeks) targetTotalWeeks = maxOf(20, w).coerceAtMost(30)
                setOf(w)
            } else {
                emptySet()
            }
        } else {
            emptySet()
        }
    } else {
        emptySet()
    }

    val (startPeriod, endPeriod) = matchPeriods(timetable, startStr, endStr)
    val candidate = Course(
        id = if (isExam) {
            "exam_${java.util.UUID.randomUUID().toString().take(8)}"
        } else {
            "plg_${java.util.UUID.randomUUID().toString().take(8)}"
        },
        name = rawName,
        teacher = teacher,
        location = location,
        day = day,
        startPeriod = startPeriod,
        endPeriod = endPeriod,
        weeks = weeks,
        color = if (isExam) 13 else 14,
        note = note,
    )

    val upsert = TimetableExamDedup.upsertCourse(
        existingCourses = timetable.courses,
        incoming = candidate,
        incomingDate = dateStr,
    )
    return when (upsert.action) {
        TimetableExamDedup.Action.DUPLICATE -> AddCourseOutcome(
            action = TimetableExamDedup.Action.DUPLICATE,
            message = "「$rawName」已在课表中，未重复添加",
        )
        TimetableExamDedup.Action.UPDATED -> {
            store.update {
                it.copy(
                    totalWeeks = maxOf(it.totalWeeks, targetTotalWeeks),
                    courses = upsert.courses,
                )
            }
            AddCourseOutcome(
                action = TimetableExamDedup.Action.UPDATED,
                message = "已更新课表中的「$rawName」",
            )
        }
        TimetableExamDedup.Action.ADDED -> {
            store.update {
                it.copy(
                    totalWeeks = maxOf(it.totalWeeks, targetTotalWeeks),
                    courses = upsert.courses,
                )
            }
            val weekHint = if (weeks.isNotEmpty()) "第${weeks.first()}周 " else ""
            AddCourseOutcome(
                action = TimetableExamDedup.Action.ADDED,
                message = "已加入课表：$rawName（${weekHint}第$startPeriod-${endPeriod}节）",
            )
        }
    }
}

private fun matchPeriods(
    timetable: Timetable,
    startTime: String,
    endTime: String,
): Pair<Int, Int> {
    val periods = timetable.periods.ifEmpty { Timetable.defaultPeriods() }
    val startMin = parseHmMinutes(startTime) ?: return 1 to 2.coerceAtMost(periods.size)
    val endMin = parseHmMinutes(endTime) ?: (startMin + 90)
    val overlapped = periods.filter { p ->
        val ps = parseHmMinutes(p.start) ?: return@filter false
        val pe = parseHmMinutes(p.end) ?: return@filter false
        pe > startMin && ps < endMin
    }
    if (overlapped.isNotEmpty()) {
        return overlapped.first().index to overlapped.last().index
    }
    val nearestStart = periods.minByOrNull { p ->
        kotlin.math.abs((parseHmMinutes(p.start) ?: 0) - startMin)
    }?.index ?: 1
    val endIdx = (nearestStart + 1).coerceAtMost(periods.last().index)
    return nearestStart to endIdx
}

private fun mergeCalendarIntoTimetable(
    payloadJson: String,
    store: com.openschedule.core.data.TimetableStore,
): String {
    val obj = runCatching { JSONObject(payloadJson) }.getOrNull() ?: return "无效的校历数据"
    val mode = obj.optString("mode", "new_table")
    val requestedTableName = obj.optString("tableName", "").trim()
    val payloadSemStart = obj.optString("semesterStart", "2026-08-31").trim()
    val payloadWeeks = obj.optInt("totalWeeks", 20).coerceIn(1, 30)
    val eventsArr = obj.optJSONArray("events") ?: return "缺少校历事件"

    val active = store.active
    val effectiveSemStartStr = active.semesterStart.ifBlank { payloadSemStart }
    val semStart = runCatching { LocalDate.parse(effectiveSemStartStr) }.getOrNull()
        ?: LocalDate.of(2026, 8, 31)
    val effectiveTotalWeeks = maxOf(active.totalWeeks, payloadWeeks)

    data class GroupKey(
        val name: String,
        val day: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val color: Int,
        val note: String,
        val location: String,
    )
    val groupedWeeks = linkedMapOf<GroupKey, MutableSet<Int>>()

    for (i in 0 until eventsArr.length()) {
        val ev = eventsArr.optJSONObject(i) ?: continue
        val startDate = runCatching { LocalDate.parse(ev.optString("startDate")) }.getOrNull() ?: continue
        val endDate = runCatching { LocalDate.parse(ev.optString("endDate")) }.getOrNull() ?: startDate
        val title = ev.optString("title").trim()
        if (title.isBlank()) continue
        val detail = ev.optString("detail").trim()
        val category = ev.optString("category", "TEACHING")
        val startTime = ev.optString("startTime").trim()
        val endTime = ev.optString("endTime").trim()

        val (prefix, colorIdx, noteTag) = when (category) {
            "HOLIDAY" -> Triple("[放假] ", 1, "校历同步·放假")
            "EXAM" -> Triple("【考试】", 13, "校历同步·考试")
            "TEACHING" -> Triple("[校历] ", 5, "校历同步")
            else -> Triple("[校历] ", 0, "校历同步")
        }
        val keyBase = if (category == "EXAM") {
            TimetableExamDedup.canonicalExamName(title)
        } else if (title.startsWith("[") || title.startsWith("【")) {
            title
        } else {
            "$prefix$title"
        }
        val effectiveNoteTag = if (category == "EXAM" && startDate == endDate) {
            "$noteTag · $startDate"
        } else {
            noteTag
        }
        val loc = detail.ifBlank { "校历安排" }
        val (pStart, pEnd) = if (startTime.isNotBlank()) {
            matchPeriods(active, startTime, endTime)
        } else {
            val maxP = if (category == "EXAM") 2.coerceAtMost(active.periods.size.coerceAtLeast(1)) else 1
            1 to maxP
        }

        var cur = startDate
        while (!cur.isAfter(endDate)) {
            if (!cur.isBefore(semStart)) {
                val week = (ChronoUnit.DAYS.between(semStart, cur) / 7).toInt() + 1
                if (week in 1..effectiveTotalWeeks) {
                    val key = GroupKey(
                        name = keyBase,
                        day = cur.dayOfWeek.value,
                        startPeriod = pStart,
                        endPeriod = pEnd,
                        color = colorIdx,
                        note = effectiveNoteTag,
                        location = loc,
                    )
                    groupedWeeks.getOrPut(key) { linkedSetOf() }.add(week)
                }
            }
            cur = cur.plusDays(1)
        }
    }

    val existingPlusAccepted = active.courses.toMutableList()
    val generated = mutableListOf<Course>()
    groupedWeeks.forEach { (key, weeks) ->
        val candidate = Course(
            id = "cal_${java.util.UUID.randomUUID().toString().take(8)}",
            name = key.name,
            teacher = "华农校历",
            location = key.location,
            day = key.day,
            startPeriod = key.startPeriod,
            endPeriod = key.endPeriod,
            weeks = weeks.toSet(),
            color = key.color,
            note = key.note,
        )
        val dupIdx = TimetableExamDedup.findDuplicateIndex(existingPlusAccepted, candidate)
        if (dupIdx < 0) {
            generated += candidate
            existingPlusAccepted += candidate
        }
    }

    return if (mode == "new_table") {
        val mergedTimetable = active.copy(
            semesterStart = effectiveSemStartStr,
            totalWeeks = effectiveTotalWeeks,
            courses = active.courses + generated,
        )
        val created = store.add(
            name = requestedTableName.ifBlank { "${active.name}·含校历" },
            timetable = mergedTimetable,
        )
        "已生成并切换至新日程表「${created.name}」（含 ${generated.size} 项校历安排）"
    } else {
        if (generated.isEmpty()) {
            "当前课表已包含全部所选校历安排"
        } else {
            store.update {
                it.copy(
                    semesterStart = it.semesterStart.ifBlank { effectiveSemStartStr },
                    totalWeeks = maxOf(it.totalWeeks, effectiveTotalWeeks),
                    courses = it.courses + generated,
                )
            }
            "已向当前课表追加 ${generated.size} 项校历安排"
        }
    }
}

private fun removeCalendarFromTimetable(
    payloadJson: String,
    store: com.openschedule.core.data.TimetableStore,
): String {
    val obj = runCatching { JSONObject(payloadJson) }.getOrNull() ?: JSONObject()
    val scope = obj.optString("scope", "all")
    val deleteTable = obj.optBoolean("deleteTable", false)
    val active = store.active

    fun isCalendarCourse(c: Course): Boolean =
        c.id.startsWith("cal_") || c.note.startsWith("校历")

    if (scope == "all") {
        if (deleteTable && active.name.contains("校历") && store.collection.value.items.size > 1) {
            val tableName = active.name
            if (store.delete(active.id)) {
                return "已删除含校历课表「$tableName」并切回原课表"
            }
        }
        val removedCount = active.courses.count { isCalendarCourse(it) }
        if (removedCount == 0) {
            return "当前课表中没有已同步的校历日程"
        }
        store.update { it.copy(courses = it.courses.filterNot(::isCalendarCourse)) }
        return "已从当前课表移除 $removedCount 项校历日程"
    }

    val dateStr = obj.optString("date").trim()
    val targetTitle = obj.optString("title").trim()
    val targetDate = runCatching { LocalDate.parse(dateStr) }.getOrNull()
    val targetWeek = if (targetDate != null && active.semesterStart.isNotBlank()) {
        val semStart = runCatching { LocalDate.parse(active.semesterStart) }.getOrNull()
        if (semStart != null && !targetDate.isBefore(semStart)) {
            ((ChronoUnit.DAYS.between(semStart, targetDate) / 7).toInt() + 1).takeIf { it in 1..active.totalWeeks }
        } else {
            null
        }
    } else {
        null
    }
    val targetDay = targetDate?.dayOfWeek?.value

    var removed = 0
    val nextCourses = active.courses.mapNotNull { c ->
        val matchesItem = if (targetTitle.isNotBlank()) {
            (isCalendarCourse(c) || c.id.startsWith("exam_")) &&
                (c.name == targetTitle || c.name.endsWith(targetTitle))
        } else {
            isCalendarCourse(c)
        }
        if (!matchesItem) return@mapNotNull c
        if (targetDay != null && c.day != targetDay) return@mapNotNull c
        if (targetWeek != null && c.weeks.isNotEmpty() && targetWeek !in c.weeks) return@mapNotNull c

        if (targetWeek != null && c.weeks.size > 1 && targetWeek in c.weeks) {
            removed++
            c.copy(weeks = c.weeks - targetWeek)
        } else {
            removed++
            null
        }
    }
    if (removed == 0) return "当前日期暂无已同步到课表的校历/考试项"
    store.update { it.copy(courses = nextCourses) }
    return "已从当前课表移除 $removed 项日程"
}

private fun parseHmMinutes(hm: String): Int? {
    val parts = hm.split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    return h * 60 + m
}
