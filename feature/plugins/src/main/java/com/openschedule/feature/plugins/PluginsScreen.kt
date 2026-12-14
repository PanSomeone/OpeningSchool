package com.openschedule.feature.plugins

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openschedule.core.data.InstalledModule
import com.openschedule.core.data.ModuleManifest
import com.openschedule.core.data.NativePluginRuntime
import com.openschedule.core.data.NativePluginSource
import com.openschedule.core.data.PluginModuleStore
import com.openschedule.core.data.PluginRuntime
import com.openschedule.core.model.TimetableImporter
import com.openschedule.core.ui.LocalFloatingNavSpace
import com.openschedule.core.ui.NavIcons
import com.openschedule.core.ui.ScreenHeader
import com.openschedule.core.ui.SectionTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class BuiltInPluginUi(
    val id: String,
    val name: String,
    val description: String,
    val iconKey: String,
    val installed: Boolean,
    val inNav: Boolean,
    val hasSettings: Boolean,
)

@Composable
fun PluginsScreen(
    viewModel: PluginsViewModel,
    plugins: List<BuiltInPluginUi>,
    moduleStore: PluginModuleStore,
    onInstall: (String) -> Unit,
    onUninstall: (String) -> Unit,
    onOpenPlugin: (String) -> Unit,
    onOpenPluginSettings: (String) -> Unit,
    onOpenSettings: () -> Unit,
    modules: List<InstalledModule> = emptyList(),
    moduleStates: Map<String, PluginRuntime.PluginState> = emptyMap(),
    canOpenModule: (String) -> Boolean = { false },
    onOpenModule: (String) -> Unit = {},
    nativePlugins: List<NativePluginRuntime.PluginInfo> = emptyList(),
    onToggleNative: (String, Boolean) -> Unit = { _, _ -> },
    onOpenNative: (String) -> Unit = {},
    onRefreshNative: () -> Unit = {},
) {
    var showMarket by remember { mutableStateOf(false) }
    var uninstalling by remember { mutableStateOf<BuiltInPluginUi?>(null) }
    var removingModule by remember { mutableStateOf<InstalledModule?>(null) }
    var batchMode by remember { mutableStateOf(false) }
    var batchSelected by remember { mutableStateOf(setOf<String>()) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    val importers by viewModel.importers.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val localImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    val tmp = File(context.cacheDir, "local-import-${System.currentTimeMillis()}.osplugin")
                    try {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            tmp.outputStream().use { out -> input.copyTo(out) }
                        } ?: return@withContext Result.failure<String>(IllegalStateException("无法读取所选文件"))
                        moduleStore.install(tmp, "").map { "${it.manifest.name} (v${it.manifest.version})" }
                    } finally {
                        tmp.delete()
                    }
                }
                res.fold(
                    onSuccess = { name ->
                        onRefreshNative()
                        Toast.makeText(context, "已安装本地模块：$name", Toast.LENGTH_SHORT).show()
                    },
                    onFailure = { err ->
                        Toast.makeText(context, "导入失败：${err.message}", Toast.LENGTH_LONG).show()
                    },
                )
            }
        }
    }

    BackHandler(enabled = showMarket) { showMarket = false }
    BackHandler(enabled = batchMode && !showMarket) {
        batchMode = false
        batchSelected = emptySet()
    }

    if (showMarket) {
        PluginMarket(
            plugins = plugins,
            importers = importers,
            moduleStore = moduleStore,
            loading = loading,
            onRefresh = viewModel::refresh,
            onRefreshNative = onRefreshNative,
            onBack = { showMarket = false },
            onInstall = onInstall,
            onUninstall = { uninstalling = it },
            onOpenPluginSettings = onOpenPluginSettings,
        )
    } else {
        val installed = plugins.filter { it.installed }
        val installedModules = modules.filter {
            it.manifest.apiVersion == ModuleManifest.API_V2 &&
                it.manifest.type != ModuleManifest.TYPE_NATIVE
        }
        val allSelectableKeys = buildList {
            installed.forEach { add("builtin:${it.id}") }
            installedModules.forEach { add("js:${it.manifest.id}") }
            nativePlugins.forEach { add("native:${it.id}") }
        }
        val deletableSelectedCount = batchSelected.count { key ->
            when {
                key.startsWith("js:") -> true
                key.startsWith("native:") -> {
                    val nid = key.removePrefix("native:")
                    nativePlugins.any { it.id == nid && it.source == NativePluginSource.DEX_MODULE }
                }
                else -> false
            }
        }
        fun toggleKey(key: String) {
            batchSelected = if (key in batchSelected) batchSelected - key else batchSelected + key
        }
        fun applyBatchEnable(enable: Boolean) {
            var count = 0
            batchSelected.forEach { key ->
                when {
                    key.startsWith("builtin:") -> {
                        val bid = key.removePrefix("builtin:")
                        if (enable) onInstall(bid) else onUninstall(bid)
                        count++
                    }
                    key.startsWith("js:") -> {
                        moduleStore.setEnabled(key.removePrefix("js:"), enable)
                        count++
                    }
                    key.startsWith("native:") -> {
                        onToggleNative(key.removePrefix("native:"), enable)
                        count++
                    }
                }
            }
            if (count > 0) {
                Toast.makeText(
                    context,
                    if (enable) "已启用 $count 个模块" else "已停用 $count 个模块",
                    Toast.LENGTH_SHORT,
                ).show()
            }
            batchMode = false
            batchSelected = emptySet()
        }

        Column(modifier = Modifier.fillMaxSize()) {
            ScreenHeader(title = if (batchMode) "批量管理" else "插件") {
                if (allSelectableKeys.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            batchMode = !batchMode
                            batchSelected = emptySet()
                        },
                    ) {
                        Icon(
                            if (batchMode) Icons.Filled.DoneAll else Icons.Filled.Checklist,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (batchMode) "完成" else "批量管理")
                    }
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Filled.Settings, contentDescription = "设置")
                }
            }

            if (batchMode) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 10.dp),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val allChecked = allSelectableKeys.isNotEmpty() &&
                                allSelectableKeys.all { it in batchSelected }
                            TextButton(
                                onClick = {
                                    batchSelected = if (allChecked) emptySet() else allSelectableKeys.toSet()
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(if (allChecked) "取消全选" else "全选 (${allSelectableKeys.size})")
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = "已选 ${batchSelected.size} 项",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = { applyBatchEnable(true) },
                                enabled = batchSelected.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            ) { Text("批量启用", maxLines = 1) }
                            FilledTonalButton(
                                onClick = { applyBatchEnable(false) },
                                enabled = batchSelected.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            ) { Text("批量停用", maxLines = 1) }
                            FilledTonalButton(
                                onClick = { confirmBatchDelete = true },
                                enabled = deletableSelectedCount > 0,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    if (deletableSelectedCount > 0) "删除($deletableSelectedCount)" else "批量删除",
                                    color = if (deletableSelectedCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = LocalFloatingNavSpace.current + 24.dp),
            ) {
                MarketButton(onClick = { showMarket = true })

                SectionTitle("已安装")
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        if (installed.isEmpty() && installedModules.isEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "还没有插件",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { showMarket = true }) { Text("打开插件市场") }
                            }
                        }
                        installed.forEachIndexed { index, plugin ->
                            val key = "builtin:${plugin.id}"
                            PluginInstalledRow(
                                plugin = plugin,
                                batchMode = batchMode,
                                checked = key in batchSelected,
                                onToggleSelect = { toggleKey(key) },
                                onOpen = { onOpenPlugin(plugin.id) },
                                onSettings = { onOpenPluginSettings(plugin.id) },
                                onRemove = { uninstalling = plugin },
                            )
                            if (index != installed.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                        if (installedModules.isNotEmpty()) {
                            if (installed.isNotEmpty()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                            Text(
                                text = "模块",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                            )
                        }
                        installedModules.forEachIndexed { index, module ->
                            val key = "js:${module.manifest.id}"
                            InstalledModuleRow(
                                module = module,
                                state = moduleStates[module.manifest.id],
                                openable = canOpenModule(module.manifest.id),
                                batchMode = batchMode,
                                checked = key in batchSelected,
                                onToggleSelect = { toggleKey(key) },
                                onOpen = { onOpenModule(module.manifest.id) },
                                onToggle = {
                                    moduleStore.setEnabled(module.manifest.id, !module.enabled)
                                },
                                onRemove = { removingModule = module },
                            )
                            if (index != installedModules.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }

                SectionTitle("原生插件")
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        if (nativePlugins.isEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "未发现原生插件。安装插件 APK 或从插件市场添加模块后点按刷新。",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = onRefreshNative) { Text("刷新") }
                            }
                        }
                        nativePlugins.forEachIndexed { index, plugin ->
                            val key = "native:${plugin.id}"
                            NativePluginRow(
                                plugin = plugin,
                                batchMode = batchMode,
                                checked = key in batchSelected,
                                onToggleSelect = { toggleKey(key) },
                                onOpen = { onOpenNative(plugin.id) },
                                onToggle = { onToggleNative(plugin.id, !plugin.enabled) },
                                onRetry = onRefreshNative,
                            )
                            if (index != nativePlugins.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                        if (nativePlugins.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TextButton(onClick = onRefreshNative) { Text("重新扫描已安装插件") }
                                TextButton(onClick = { localImportLauncher.launch(arrayOf("*/*")) }) {
                                    Text("导入本地 .osplugin")
                                }
                            }
                        } else {
                            TextButton(onClick = { localImportLauncher.launch(arrayOf("*/*")) }) {
                                Text("导入本地 .osplugin")
                            }
                        }
                    }
                }
            }
        }
    }

    uninstalling?.let { plugin ->
        AlertDialog(
            onDismissRequest = { uninstalling = null },
            title = { Text("移除「${plugin.name}」？") },
            text = { Text("插件会从列表和导航栏移除，数据会保留，可再次添加") },
            confirmButton = {
                TextButton(onClick = {
                    onUninstall(plugin.id)
                    uninstalling = null
                }) { Text("移除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { uninstalling = null }) { Text("取消") }
            },
        )
    }

    removingModule?.let { module ->
        AlertDialog(
            onDismissRequest = { removingModule = null },
            title = { Text("移除「${module.manifest.name}」？") },
            text = { Text("模块会从设备删除，主页组件与依赖它的模块会一起停止") },
            confirmButton = {
                TextButton(onClick = {
                    moduleStore.remove(module.manifest.id)
                    removingModule = null
                }) { Text("移除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { removingModule = null }) { Text("取消") }
            },
        )
    }

    if (confirmBatchDelete) {
        val jsToDelete = batchSelected.filter { it.startsWith("js:") }.map { it.removePrefix("js:") }
        val nativeToDelete = batchSelected.filter { it.startsWith("native:") }
            .map { it.removePrefix("native:") }
            .filter { nid -> nativePlugins.any { it.id == nid && it.source == NativePluginSource.DEX_MODULE } }
        val totalDel = jsToDelete.size + nativeToDelete.size
        AlertDialog(
            onDismissRequest = { confirmBatchDelete = false },
            title = { Text("批量删除所选模块？") },
            text = { Text("将从设备删除 $totalDel 个已下载模块（内置插件与外部 APK 不会被删除）。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        jsToDelete.forEach { moduleStore.remove(it) }
                        nativeToDelete.forEach { moduleStore.remove(it) }
                        if (nativeToDelete.isNotEmpty()) onRefreshNative()
                        confirmBatchDelete = false
                        batchSelected = emptySet()
                        batchMode = false
                        Toast.makeText(context, "已删除 $totalDel 个模块", Toast.LENGTH_SHORT).show()
                    },
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmBatchDelete = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun MarketButton(onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Storefront,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
            ) {
                Text(
                    text = "插件市场",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = "添加或移除功能",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
            }
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun PluginInstalledRow(
    plugin: BuiltInPluginUi,
    batchMode: Boolean,
    checked: Boolean,
    onToggleSelect: () -> Unit,
    onOpen: () -> Unit,
    onSettings: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = if (batchMode) onToggleSelect else onOpen)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (batchMode) {
            Checkbox(checked = checked, onCheckedChange = { onToggleSelect() })
            Spacer(Modifier.width(4.dp))
        }
        PluginIcon(plugin.iconKey)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(plugin.name, style = MaterialTheme.typography.bodyLarge)
                if (plugin.inNav) {
                    Spacer(Modifier.size(8.dp))
                    Tag("导航")
                }
            }
            Text(
                text = plugin.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "点按进入",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (!batchMode) {
            if (plugin.hasSettings) {
                IconButton(onClick = onSettings) {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = "设置",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            IconButton(onClick = onRemove) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "移除插件",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun InstalledModuleRow(
    module: InstalledModule,
    state: PluginRuntime.PluginState?,
    openable: Boolean,
    batchMode: Boolean,
    checked: Boolean,
    onToggleSelect: () -> Unit,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onRemove: () -> Unit,
) {
    val typeLabel = if (module.manifest.type == ModuleManifest.TYPE_APP) "应用模块" else "导入模块"
    val statusText = when {
        !module.enabled -> "已停用"
        state == null -> "待启动"
        state.status == PluginRuntime.Status.Active -> "运行中"
        state.status == PluginRuntime.Status.Blocked -> state.message
        state.status == PluginRuntime.Status.Error -> "出错：${state.message}"
        state.status == PluginRuntime.Status.Loading -> "启动中"
        else -> ""
    }
    val statusColor = when {
        !module.enabled || state?.status == PluginRuntime.Status.Blocked ->
            MaterialTheme.colorScheme.onSurfaceVariant

        state?.status == PluginRuntime.Status.Error -> MaterialTheme.colorScheme.error
        state?.status == PluginRuntime.Status.Active -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .let { base ->
                when {
                    batchMode -> base.clickable(onClick = onToggleSelect)
                    openable -> base.clickable(onClick = onOpen)
                    else -> base
                }
            }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (batchMode) {
            Checkbox(checked = checked, onCheckedChange = { onToggleSelect() })
            Spacer(Modifier.width(4.dp))
        }
        PluginIcon(module.manifest.iconKey)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(module.manifest.name, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.size(8.dp))
                Tag(typeLabel)
                if (module.manifest.version.isNotBlank() && module.manifest.version != "1.0.0") {
                    Spacer(Modifier.size(4.dp))
                    Text(
                        module.manifest.version,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (module.manifest.requires.isNotEmpty()) {
                Text(
                    text = "依赖：${module.manifest.requires.joinToString("、")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = statusColor,
            )
            if (openable) {
                Text(
                    text = "点按进入",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (!batchMode) {
            Switch(
                checked = module.enabled,
                onCheckedChange = { onToggle() },
            )
            IconButton(onClick = onRemove) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "移除模块",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun NativePluginRow(
    plugin: NativePluginRuntime.PluginInfo,
    batchMode: Boolean,
    checked: Boolean,
    onToggleSelect: () -> Unit,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onRetry: () -> Unit,
) {
    val statusText = when (plugin.status) {
        NativePluginRuntime.Status.Active -> "运行中"
        NativePluginRuntime.Status.Disabled -> "已停用"
        NativePluginRuntime.Status.Incompatible -> plugin.message
        NativePluginRuntime.Status.Error -> if (plugin.message.isBlank()) "加载失败" else plugin.message
    }
    val statusColor = when (plugin.status) {
        NativePluginRuntime.Status.Active -> MaterialTheme.colorScheme.primary
        NativePluginRuntime.Status.Error -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = if (batchMode) onToggleSelect else onOpen)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (batchMode) {
            Checkbox(checked = checked, onCheckedChange = { onToggleSelect() })
            Spacer(Modifier.width(4.dp))
        }
        PluginIcon(plugin.iconKey)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = plugin.label,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.size(8.dp))
                Tag(if (plugin.source == NativePluginSource.DEX_MODULE) "模块" else "APK")
                if (plugin.version.isNotBlank()) {
                    Spacer(Modifier.size(6.dp))
                    Text(
                        plugin.version,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = statusColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (plugin.status == NativePluginRuntime.Status.Error) {
                TextButton(
                    onClick = onRetry,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Text("重试", style = MaterialTheme.typography.labelMedium)
                }
            }
            val slots = buildList {
                if (plugin.screens.isNotEmpty()) add("${plugin.screens.size} 个页面")
                if (plugin.widgets.isNotEmpty()) add("${plugin.widgets.size} 个组件")
            }
            if (slots.isNotEmpty()) {
                Text(
                    text = slots.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = if (plugin.screens.isNotEmpty()) "点按进入" else "点按查看状态",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (!batchMode) {
            Switch(checked = plugin.enabled, onCheckedChange = { onToggle() })
        }
    }
}

@Composable
private fun PluginMarket(
    plugins: List<BuiltInPluginUi>,
    importers: List<TimetableImporter>,
    moduleStore: PluginModuleStore,
    loading: Boolean,
    onRefresh: () -> Unit,
    onRefreshNative: () -> Unit,
    onBack: () -> Unit,
    onInstall: (String) -> Unit,
    onUninstall: (BuiltInPluginUi) -> Unit,
    onOpenPluginSettings: (String) -> Unit,
) {
    val context = LocalContext.current
    val marketViewModel: PluginMarketViewModel = viewModel(
        factory = remember(context) {
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return PluginMarketViewModel(
                        context.applicationContext,
                        moduleStore,
                    ) as T
                }
            }
        },
    )
    androidx.compose.runtime.LaunchedEffect(marketViewModel, onRefreshNative, onRefresh) {
        marketViewModel.onModulesChanged = {
            onRefreshNative()
            onRefresh()
        }
    }
    var pendingUninstallIds by remember { mutableStateOf<List<String>>(emptyList()) }
    val marketPlugins by marketViewModel.plugins.collectAsStateWithLifecycle()
    val marketLoading by marketViewModel.loading.collectAsStateWithLifecycle()
    val marketError by marketViewModel.error.collectAsStateWithLifecycle()
    val installedPackages by marketViewModel.installed.collectAsStateWithLifecycle()
    val installedVersions by marketViewModel.installedVersions.collectAsStateWithLifecycle()
    val downloads by marketViewModel.downloads.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(CATEGORY_ALL) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    val localImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            val tmp = File(context.cacheDir, "market-import-${System.currentTimeMillis()}.osplugin")
            val copied = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { out -> input.copyTo(out) }
                }
                tmp.isFile && tmp.length() > 0
            }.getOrDefault(false)
            if (copied) {
                marketViewModel.importLocalModule(tmp) { res ->
                    onRefresh()
                    res.fold(
                        onSuccess = { label ->
                            Toast.makeText(context, "已导入并启用：$label", Toast.LENGTH_SHORT).show()
                        },
                        onFailure = { err ->
                            Toast.makeText(context, "导入失败：${err.message}", Toast.LENGTH_LONG).show()
                        },
                    )
                }
            } else {
                tmp.delete()
                Toast.makeText(context, "无法读取所选模块包", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val needle = query.trim()
    fun matches(vararg values: String): Boolean =
        needle.isBlank() || values.any { it.contains(needle, ignoreCase = true) }

    val visibleBuiltins = plugins.filter { matches(it.name, it.description) }
    val visibleImporters = importers.filter { matches(it.name, it.description, it.id) }
    val onlineForCategory = marketPlugins.filter { plugin ->
        when (category) {
            CATEGORY_BUILTIN -> false
            CATEGORY_ADAPTER -> plugin.category.contains("适配")
            CATEGORY_TOOL -> !plugin.category.contains("适配")
            else -> true
        }
    }
    val visibleOnline = onlineForCategory.filter {
        matches(it.name, it.description, it.category)
    }
    val showBuiltins = category == CATEGORY_ALL || category == CATEGORY_BUILTIN
    val showAdapters = category == CATEGORY_ALL || category == CATEGORY_ADAPTER

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "插件市场",
            leading = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            },
        ) {
            TextButton(onClick = { localImportLauncher.launch(arrayOf("*/*")) }) {
                Text("本地导入")
            }
            IconButton(
                onClick = {
                    onRefresh()
                    marketViewModel.refresh()
                },
                enabled = !loading && !marketLoading,
            ) {
                if (loading || marketLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = "刷新插件目录")
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = LocalFloatingNavSpace.current + 24.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = { Text("搜索插件") },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                items(CATEGORIES) { item ->
                    FilterChip(
                        selected = category == item,
                        onClick = { category = item },
                        label = { Text(item) },
                    )
                }
            }

            if (category != CATEGORY_BUILTIN) {
                OnlinePluginsSection(
                    plugins = visibleOnline,
                    loading = marketLoading,
                    error = marketError,
                    installed = installedPackages,
                    installedVersions = installedVersions,
                    downloads = downloads,
                    selected = selected,
                    onToggle = { id ->
                        selected = if (id in selected) selected - id else selected + id
                    },
                    onSelectAll = { ids ->
                        selected = if (ids.isNotEmpty() && selected.containsAll(ids)) {
                            emptySet()
                        } else {
                            ids
                        }
                    },
                    onDownload = { ids ->
                        marketViewModel.download(ids)
                        selected = emptySet()
                    },
                    onUpgradeAll = {
                        marketViewModel.upgradeAll()
                        selected = emptySet()
                    },
                    onRetryCatalog = marketViewModel::refresh,
                    onInstall = { plugin, file ->
                        if (plugin.isModule) {
                            marketViewModel.installModule(plugin, file)
                        } else {
                            installApk(context, file)
                        }
                    },
                    onRemoveModule = { id -> pendingUninstallIds = listOf(id) },
                    onRemoveModules = { ids -> pendingUninstallIds = ids.toList() },
                )
            }

            if (showBuiltins) {
            SectionTitle("内置插件")
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    if (visibleBuiltins.isEmpty()) {
                        Text(
                            text = if (needle.isBlank()) "暂无内置插件" else "没有匹配的内置插件",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 14.dp),
                        )
                    }
                    visibleBuiltins.forEachIndexed { index, plugin ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PluginIcon(plugin.iconKey)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 12.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(plugin.name, style = MaterialTheme.typography.bodyLarge)
                                    if (plugin.installed) {
                                        Spacer(Modifier.size(8.dp))
                                        Tag("已安装")
                                    }
                                }
                                Text(
                                    text = plugin.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (plugin.installed) {
                                if (plugin.hasSettings) {
                                    IconButton(onClick = { onOpenPluginSettings(plugin.id) }) {
                                        Icon(
                                            Icons.Filled.Settings,
                                            contentDescription = "设置",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                                TextButton(onClick = { onUninstall(plugin) }) {
                                    Text("移除", color = MaterialTheme.colorScheme.error)
                                }
                            } else {
                                FilledTonalButton(onClick = { onInstall(plugin.id) }) {
                                    Text("添加")
                                }
                            }
                        }
                        if (index != visibleBuiltins.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
            }

            if (showAdapters) {
            SectionTitle("导入适配器")
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    if (loading && visibleImporters.isEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 16.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp,
                            )
                        }
                    }
                    if (visibleImporters.isEmpty() && !loading) {
                        Text(
                            text = if (needle.isBlank()) "暂无适配器" else "没有匹配的适配器",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 14.dp),
                        )
                    }
                    visibleImporters.forEachIndexed { index, importer ->
                        val external = importer.id.startsWith("external:")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = importer.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                    Spacer(Modifier.size(8.dp))
                                    Tag(if (external) "外部" else "内置")
                                }
                                if (importer.description.isNotBlank()) {
                                    Text(
                                        text = importer.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = importer.id.removePrefix("external:"),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                        if (index != visibleImporters.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
            }
        }
    }

    if (pendingUninstallIds.isNotEmpty()) {
        val names = pendingUninstallIds.mapNotNull { id ->
            marketPlugins.firstOrNull { it.id == id }?.name ?: id
        }
        AlertDialog(
            onDismissRequest = { pendingUninstallIds = emptyList() },
            title = {
                Text(
                    if (pendingUninstallIds.size == 1) "卸载「${names.first()}」？" else "批量卸载 ${pendingUninstallIds.size} 个插件？",
                )
            },
            text = { Text("卸载后将立即停用并从设备删除模块包，可随时在插件市场重新一键安装。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        marketViewModel.uninstallModules(pendingUninstallIds)
                        selected = selected - pendingUninstallIds.toSet()
                        Toast.makeText(
                            context,
                            "已卸载 ${pendingUninstallIds.size} 个插件",
                            Toast.LENGTH_SHORT,
                        ).show()
                        pendingUninstallIds = emptyList()
                    },
                ) { Text("卸载", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingUninstallIds = emptyList() }) { Text("取消") }
            },
        )
    }
}

private const val CATEGORY_ALL = "全部"
private const val CATEGORY_BUILTIN = "内置"
private const val CATEGORY_ADAPTER = "适配器"
private const val CATEGORY_TOOL = "工具"
private val CATEGORIES = listOf(CATEGORY_ALL, CATEGORY_BUILTIN, CATEGORY_ADAPTER, CATEGORY_TOOL)

@Composable
private fun OnlinePluginsSection(
    plugins: List<MarketPlugin>,
    loading: Boolean,
    error: String?,
    installed: Set<String>,
    installedVersions: Map<String, String>,
    downloads: Map<String, MarketDownload>,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onSelectAll: (Set<String>) -> Unit,
    onDownload: (Set<String>) -> Unit,
    onUpgradeAll: () -> Unit,
    onRetryCatalog: () -> Unit,
    onInstall: (MarketPlugin, File) -> Unit,
    onRemoveModule: (String) -> Unit,
    onRemoveModules: (Set<String>) -> Unit,
) {
    SectionTitle("在线插件")
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            if (loading && plugins.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            }
            if (error != null && plugins.isEmpty() && !loading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRetryCatalog) { Text("重试") }
                }
            }
            if (plugins.isEmpty() && !loading && error == null) {
                Text(
                    text = "没有匹配的在线插件",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 14.dp),
                )
            }

            val updatableIds = plugins.filter { plugin ->
                val curVer = installedVersions[plugin.id].orEmpty()
                plugin.id in installed && plugin.isModule && curVer.isNotBlank() &&
                    compareSemverUi(plugin.version, curVer) > 0 &&
                    downloads[plugin.id] !is MarketDownload.Downloading &&
                    downloads[plugin.id] !is MarketDownload.Queued
            }.map { it.id }.toSet()

            val selectable = plugins.filter { plugin ->
                (plugin.isModule || plugin.id !in installed) && when (downloads[plugin.id]) {
                    is MarketDownload.Downloading,
                    is MarketDownload.Queued,
                    -> false
                    else -> true
                }
            }
            val selectedHere = plugins.map { it.id }.filter { it in selected }.toSet()
            val selectedActionableDownload = selectedHere.filter { id ->
                val p = plugins.firstOrNull { it.id == id } ?: return@filter false
                id !in installed || id in updatableIds || !p.isModule
            }.toSet()
            val selectedRemovable = selectedHere.filter { id ->
                val p = plugins.firstOrNull { it.id == id }
                p != null && p.isModule && id in installed
            }.toSet()

            if (plugins.isNotEmpty()) {
                if (updatableIds.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "发现 ${updatableIds.size} 个插件可升级",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        Button(onClick = onUpgradeAll) {
                            Text("一键升级全部 (${updatableIds.size})")
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "已选 ${selectedHere.size} 项",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = { onSelectAll(selectable.map { it.id }.toSet()) },
                        enabled = selectable.isNotEmpty(),
                    ) {
                        Text(
                            if (selectable.isNotEmpty() && selectedHere.containsAll(selectable.map { it.id })) {
                                "取消全选"
                            } else {
                                "全选"
                            },
                        )
                    }
                    if (selectedRemovable.isNotEmpty()) {
                        TextButton(onClick = { onRemoveModules(selectedRemovable) }) {
                            Text("卸载(${selectedRemovable.size})", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Button(
                        onClick = { onDownload(selectedActionableDownload) },
                        enabled = selectedActionableDownload.isNotEmpty(),
                    ) {
                        Text("一键安装/升级", fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
                    }
                }
                Text(
                    text = "支持一键下载并自动校验安装或升级，无需二次点击",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }

            plugins.forEachIndexed { index, plugin ->
                val download = downloads[plugin.id] ?: MarketDownload.Idle
                val installedVer = installedVersions[plugin.id]
                val hasUpdate = plugin.id in installed && plugin.isModule &&
                    !installedVer.isNullOrBlank() && compareSemverUi(plugin.version, installedVer) > 0
                OnlinePluginRow(
                    plugin = plugin,
                    installed = plugin.id in installed,
                    installedVersion = installedVer,
                    hasUpdate = hasUpdate,
                    download = download,
                    selected = plugin.id in selected,
                    selectable = selectable.any { it.id == plugin.id },
                    onToggle = { onToggle(plugin.id) },
                    onDownload = { onDownload(setOf(plugin.id)) },
                    onInstall = onInstall,
                    onRemoveModule = onRemoveModule,
                )
                if (index != plugins.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@Composable
private fun OnlinePluginRow(
    plugin: MarketPlugin,
    installed: Boolean,
    installedVersion: String?,
    hasUpdate: Boolean,
    download: MarketDownload,
    selected: Boolean,
    selectable: Boolean,
    onToggle: () -> Unit,
    onDownload: () -> Unit,
    onInstall: (MarketPlugin, File) -> Unit,
    onRemoveModule: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier.size(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (plugin.isModule || !installed) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onToggle() },
                    enabled = selectable,
                )
            }
        }
        PluginIcon(plugin.iconKey)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = plugin.name,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                if (hasUpdate && installedVersion != null) {
                    Tag("v$installedVersion → v${plugin.version}")
                } else if (installed) {
                    Tag(if (!installedVersion.isNullOrBlank()) "已安装 v$installedVersion" else "已安装")
                } else if (plugin.version.isNotBlank()) {
                    Tag("v${plugin.version}")
                }
            }
            if (plugin.description.isNotBlank()) {
                Text(
                    text = plugin.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Row(
                modifier = Modifier.padding(top = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = plugin.category,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (plugin.sizeBytes > 0) {
                    Text(
                        text = "  ${formatSize(plugin.sizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            when (download) {
                is MarketDownload.Downloading -> {
                    LinearProgressIndicator(
                        progress = { download.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    )
                    Text(
                        text = "下载中 ${(download.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                MarketDownload.Queued -> Text(
                    text = "排队中",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )

                is MarketDownload.Ready -> Row(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (download.verified) "已下载 · 校验通过" else "已下载 · 未校验",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (download.verified) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(onClick = { onInstall(plugin, download.file) }) {
                        Icon(
                            if (plugin.isModule) Icons.Filled.Extension else Icons.Filled.InstallMobile,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (hasUpdate) "启用更新" else if (plugin.isModule) "启用模块" else "安装",
                        )
                    }
                }

                is MarketDownload.Failed -> Row(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = download.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDownload) { Text("重试") }
                }

                else -> Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (hasUpdate) {
                        Button(onClick = onDownload) {
                            Text("一键升级 v${plugin.version}")
                        }
                    } else if (!installed) {
                        FilledTonalButton(onClick = onDownload) {
                            Text("一键安装")
                        }
                    }
                    if (installed && plugin.isModule) {
                        TextButton(onClick = { onRemoveModule(plugin.id) }) {
                            Text("卸载", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

private fun compareSemverUi(a: String, b: String): Int {
    val pa = a.removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
    val pb = b.removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
    val len = maxOf(pa.size, pb.size)
    for (i in 0 until len) {
        val diff = (pa.getOrElse(i) { 0 }).compareTo(pb.getOrElse(i) { 0 })
        if (diff != 0) return diff
    }
    return 0
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0) return ""
    val mb = bytes / 1024.0 / 1024.0
    return if (mb >= 1) String.format(Locale.US, "%.1f MB", mb) else "${bytes / 1024} KB"
}

private fun installApk(context: Context, file: File) {
    if (!file.isFile) {
        Toast.makeText(context, "安装包不存在，请重新下载", Toast.LENGTH_LONG).show()
        return
    }
    val uri = runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull()
    if (uri == null) {
        Toast.makeText(context, "无法读取安装包", Toast.LENGTH_LONG).show()
        return
    }
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val opened = runCatching { context.startActivity(intent) }.isSuccess
    if (!opened) {
        Toast.makeText(context, "无法启动安装器，请允许安装未知应用", Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun PluginIcon(iconKey: String) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Box(
            modifier = Modifier.size(38.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = NavIcons.icon(iconKey),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun Tag(text: String) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

