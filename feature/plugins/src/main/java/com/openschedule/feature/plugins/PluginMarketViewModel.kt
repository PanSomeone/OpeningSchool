package com.openschedule.feature.plugins

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openschedule.core.data.AppLog
import com.openschedule.core.data.PluginModuleStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

@Serializable
data class MarketCatalog(
    val version: Int = 1,
    val plugins: List<MarketPlugin> = emptyList(),
)

@Serializable
data class MarketPlugin(
    val id: String,
    val name: String,
    val description: String = "",
    val category: String = "工具",
    val version: String = "",
    val url: String = "",
    val fallbackUrl: String = "",
    val sha256: String = "",
    val sizeBytes: Long = 0,
    val packageName: String = "",
    val iconKey: String = "extension",
    val type: String = TYPE_APK,
) {
    val isModule: Boolean get() = type == TYPE_MODULE

    companion object {
        const val TYPE_APK = "apk"
        const val TYPE_MODULE = "module"
    }
}

sealed interface MarketDownload {
    data object Idle : MarketDownload
    data object Queued : MarketDownload
    data class Downloading(val progress: Float) : MarketDownload
    data class Ready(val file: File, val verified: Boolean) : MarketDownload
    data class Failed(val message: String) : MarketDownload
}

class PluginMarketViewModel(
    private val context: Context,
    private val moduleStore: PluginModuleStore,
    autoRefresh: Boolean = true,
) : ViewModel() {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val prefs = context.getSharedPreferences("openschedule_market", Context.MODE_PRIVATE)

    private val _plugins = MutableStateFlow<List<MarketPlugin>>(emptyList())
    val plugins: StateFlow<List<MarketPlugin>> = _plugins.asStateFlow()

    private val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _installed = MutableStateFlow<Set<String>>(emptySet())
    val installed: StateFlow<Set<String>> = _installed.asStateFlow()

    private val _installedVersions = MutableStateFlow<Map<String, String>>(emptyMap())
    val installedVersions: StateFlow<Map<String, String>> = _installedVersions.asStateFlow()

    private val _downloads = MutableStateFlow<Map<String, MarketDownload>>(emptyMap())
    val downloads: StateFlow<Map<String, MarketDownload>> = _downloads.asStateFlow()

    private var catalogJob: Job? = null
    private var autoUpgradeJob: Job? = null
    private var autoUpgradeCheckedThisSession = false
    var onModulesChanged: (() -> Unit)? = null

    init {
        if (autoRefresh) {
            refresh()
        } else {
            refreshInstalled()
            _loading.value = false
        }
    }

    fun refresh() {
        catalogJob?.cancel()
        _loading.value = true
        _error.value = null
        catalogJob = viewModelScope.launch {
            val catalog = withContext(Dispatchers.IO) { loadCatalog() }
            if (catalog == null) {
                _error.value = "插件目录暂时不可用"
                _loading.value = false
                return@launch
            }
            _plugins.value = catalog.plugins
            refreshInstalled()
            _loading.value = false
        }
    }

    fun refreshInstalled() {
        val versions = mutableMapOf<String, String>()
        val installed = mutableSetOf<String>()
        moduleStore.modules.value.forEach { mod ->
            installed += mod.manifest.id
            versions[mod.manifest.id] = mod.manifest.version
        }
        _plugins.value.mapNotNullTo(installed) { plugin ->
            if (plugin.packageName.isBlank()) {
                null
            } else {
                plugin.id.takeIf {
                    runCatching {
                        context.packageManager.getPackageInfo(plugin.packageName, 0)
                    }.isSuccess
                }
            }
        }
        _installed.value = installed
        _installedVersions.value = versions
    }

    fun hasUpdate(plugin: MarketPlugin): Boolean {
        val current = _installedVersions.value[plugin.id] ?: return false
        return compareSemver(plugin.version, current) > 0
    }

    fun importLocalModule(file: File, onDone: (Result<String>) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                moduleStore.install(file, "")
            }
            file.delete()
            result.fold(
                onSuccess = { mod ->
                    refreshInstalled()
                    _downloads.update { current -> current - mod.manifest.id }
                    onModulesChanged?.invoke()
                    AppLog.i("Market", "本地导入模块 ${mod.manifest.id} v${mod.manifest.version}")
                    onDone(Result.success("${mod.manifest.name} (v${mod.manifest.version})"))
                },
                onFailure = { err ->
                    onDone(Result.failure(err))
                },
            )
        }
    }

    fun installModule(plugin: MarketPlugin, file: File) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                moduleStore.install(file, plugin.sha256)
            }
            result.fold(
                onSuccess = {
                    file.delete()
                    refreshInstalled()
                    _downloads.update { current -> current - plugin.id }
                    onModulesChanged?.invoke()
                    AppLog.i("Market", "模块 ${plugin.id} 已安装")
                },
                onFailure = { error ->
                    _downloads.update {
                        it + (plugin.id to MarketDownload.Failed(
                            error.message ?: "模块安装失败",
                        ))
                    }
                },
            )
        }
    }

    fun uninstallModule(id: String) {
        moduleStore.remove(id)
        _downloads.update { current -> current - id }
        refreshInstalled()
        onModulesChanged?.invoke()
    }

    fun uninstallModules(ids: Collection<String>) {
        val unique = ids.distinct().filter { it in _installed.value }
        if (unique.isEmpty()) return
        unique.forEach { id -> moduleStore.remove(id) }
        _downloads.update { current -> current - unique.toSet() }
        refreshInstalled()
        onModulesChanged?.invoke()
    }

    fun upgradeAll() {
        val updatableIds = findUpdatableInstalledPlugins(_plugins.value, _installedVersions.value)
            .map { it.id }
        if (updatableIds.isNotEmpty()) {
            download(updatableIds)
        }
    }

    /**
     * Automatically updates installed plugins that have a newer cloud version.
     * Always triggers immediately when [currentVersionCode] advances (app version update),
     * and once per app session while [enabled] is true.
     */
    fun autoUpgradeInstalledIfNeeded(
        currentVersionCode: Long,
        enabled: Boolean,
        onUpgraded: (List<MarketPlugin>) -> Unit = {},
    ) {
        if (!enabled) return
        val lastRecordedVersion = prefs.getLong(KEY_LAST_APP_VERSION_CODE, -1L)
        val appJustUpdated = lastRecordedVersion in 1 until currentVersionCode
        if (!appJustUpdated && autoUpgradeCheckedThisSession) return
        if (autoUpgradeJob?.isActive == true) return
        autoUpgradeCheckedThisSession = true

        autoUpgradeJob = viewModelScope.launch {
            if (appJustUpdated) {
                AppLog.i(
                    "Market",
                    "检测到应用版本更新 ($lastRecordedVersion -> $currentVersionCode)，自动检查已安装插件更新",
                )
            }
            val (catalog, remoteFetched) = withContext(Dispatchers.IO) { loadCatalogWithSource() }
            if (catalog == null) return@launch
            _plugins.value = catalog.plugins
            refreshInstalled()

            if (remoteFetched && currentVersionCode > 0L) {
                prefs.edit().putLong(KEY_LAST_APP_VERSION_CODE, currentVersionCode).apply()
            }

            val targets = findUpdatableInstalledPlugins(catalog.plugins, _installedVersions.value)
                .filter { plugin ->
                    when (_downloads.value[plugin.id]) {
                        is MarketDownload.Ready,
                        is MarketDownload.Downloading,
                        is MarketDownload.Queued,
                        -> false

                        else -> true
                    }
                }
            if (targets.isEmpty()) return@launch

            _downloads.update { current ->
                current + targets.associate { it.id to MarketDownload.Queued }
            }
            val upgraded = mutableListOf<MarketPlugin>()
            targets.chunked(MAX_PARALLEL).forEach { batch ->
                batch.map { plugin ->
                    async(Dispatchers.IO) {
                        val before = moduleStore.modules.value
                            .firstOrNull { it.manifest.id == plugin.id }
                            ?.manifest
                            ?.version
                        downloadOne(plugin)
                        val after = moduleStore.modules.value
                            .firstOrNull { it.manifest.id == plugin.id }
                            ?.manifest
                            ?.version
                        if (after != null && after != before && compareSemver(after, before ?: "") > 0) {
                            plugin
                        } else {
                            null
                        }
                    }
                }.awaitAll().filterNotNullTo(upgraded)
            }
            if (upgraded.isNotEmpty()) {
                AppLog.i(
                    "Market",
                    "自动更新完成：${upgraded.joinToString { "${it.id}->v${it.version}" }}",
                )
                onUpgraded(upgraded)
            }
        }
    }

    fun download(ids: Collection<String>) {
        val targets = ids
            .distinct()
            .mapNotNull { id -> _plugins.value.firstOrNull { it.id == id } }
            .filter { plugin ->
                val updatable = hasUpdate(plugin)
                val notYetInstalled = plugin.id !in _installed.value
                (notYetInstalled || updatable) && when (_downloads.value[plugin.id]) {
                    is MarketDownload.Ready,
                    is MarketDownload.Downloading,
                    is MarketDownload.Queued,
                    -> false

                    else -> true
                }
            }
        if (targets.isEmpty()) return

        _downloads.update { current ->
            current + targets.associate { it.id to MarketDownload.Queued }
        }
        viewModelScope.launch {
            targets.chunked(MAX_PARALLEL).forEach { batch ->
                batch.map { plugin ->
                    async(Dispatchers.IO) { downloadOne(plugin) }
                }.awaitAll()
            }
        }
    }

    private fun loadCatalog(): MarketCatalog? = loadCatalogWithSource().first

    private fun loadCatalogWithSource(): Pair<MarketCatalog?, Boolean> {
        val bundled = runCatching {
            val raw = context.assets.open(ASSET_CATALOG).bufferedReader().use { it.readText() }
            json.decodeFromString<MarketCatalog>(raw).withoutDemos()
        }.getOrNull()

        val remote = REMOTE_CATALOGS.firstNotNullOfOrNull { url ->
            runCatching { fetchCatalog(url) }
                .getOrNull()
                ?.withoutDemos()
                ?.takeIf { it.plugins.isNotEmpty() }
        }
        if (remote != null && remote.plugins.isNotEmpty()) {
            prefs.edit().putString(KEY_CACHE, json.encodeToString(remote)).apply()
            return mergeCatalogs(primary = remote, fallback = bundled) to true
        }
        val cached = prefs.getString(KEY_CACHE, null)?.let { raw ->
            runCatching { json.decodeFromString<MarketCatalog>(raw).withoutDemos() }.getOrNull()
        }
        if (cached != null && cached.plugins.isNotEmpty()) {
            return mergeCatalogs(primary = cached, fallback = bundled) to false
        }
        return bundled to false
    }

    private fun MarketCatalog.withoutDemos(): MarketCatalog =
        copy(plugins = plugins.filterNot { it.id.startsWith("demo.") })

    private fun mergeCatalogs(primary: MarketCatalog, fallback: MarketCatalog?): MarketCatalog {
        val cleanPrimary = primary.withoutDemos()
        val cleanFallback = fallback?.withoutDemos()
        if (cleanFallback == null || cleanFallback.plugins.isEmpty()) return cleanPrimary
        val mergedById = linkedMapOf<String, MarketPlugin>()
        cleanPrimary.plugins.forEach { mergedById[it.id] = it }
        cleanFallback.plugins.forEach { candidate ->
            val existing = mergedById[candidate.id]
            if (existing == null) {
                mergedById[candidate.id] = candidate
            } else {
                val winner = if (compareSemver(candidate.version, existing.version) > 0) {
                    candidate
                } else {
                    existing
                }
                val other = if (winner === candidate) existing else candidate
                mergedById[candidate.id] = winner.copy(
                    fallbackUrl = winner.fallbackUrl.ifBlank { other.fallbackUrl },
                )
            }
        }
        return cleanPrimary.copy(plugins = mergedById.values.toList())
    }

    private fun fetchCatalog(url: String): MarketCatalog {
        val sep = if ('?' in url) '&' else '?'
        val bustedUrl = "$url${sep}t=${System.currentTimeMillis()}"
        val connection = URL(bustedUrl).openConnection() as HttpURLConnection
        connection.connectTimeout = 4_000
        connection.readTimeout = 6_000
        connection.requestMethod = "GET"
        connection.useCaches = false
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("Cache-Control", "no-cache")
        connection.setRequestProperty("Pragma", "no-cache")
        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("catalog HTTP ${connection.responseCode}")
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            return json.decodeFromString<MarketCatalog>(body)
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun downloadOne(plugin: MarketPlugin) {
        _downloads.update { it + (plugin.id to MarketDownload.Downloading(0f)) }
        val dir = File(context.cacheDir, "market").apply { mkdirs() }
        val suffix = if (plugin.isModule) "osplugin" else "apk"
        val target = File(dir, "${plugin.id}-${plugin.version}.$suffix")
        val temp = File(dir, "${plugin.id}.part")
        if (plugin.url.startsWith("asset://")) {
            downloadBundled(plugin, temp, target)
            return
        }
        val urls = listOf(plugin.url, plugin.fallbackUrl)
            .filter { it.startsWith("https://") }
            .distinct()
        if (urls.isEmpty()) {
            _downloads.update {
                it + (plugin.id to MarketDownload.Failed("缺少有效的 HTTPS 下载地址"))
            }
            return
        }
        var lastError: Exception? = null
        for (sourceUrl in urls) {
            temp.delete()
            _downloads.update { it + (plugin.id to MarketDownload.Downloading(0f)) }
            var connection: HttpURLConnection? = null
            try {
                val http = URL(sourceUrl).openConnection() as HttpURLConnection
                connection = http
                http.connectTimeout = 10_000
                http.readTimeout = 30_000
                http.requestMethod = "GET"
                http.instanceFollowRedirects = true
                http.setRequestProperty("User-Agent", "OpeningSchool/${plugin.version}")
                if (http.responseCode !in 200..299) {
                    throw IOException("HTTP ${http.responseCode}")
                }
                val total = http.contentLengthLong.takeIf { it > 0 } ?: plugin.sizeBytes
                val digest = MessageDigest.getInstance("SHA-256")
                var copied = 0L
                var shown = -1
                http.inputStream.use { input ->
                    temp.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            copied += read
                            val percent = if (total > 0) {
                                ((copied * 100) / total).toInt().coerceIn(0, 100)
                            } else {
                                0
                            }
                            if (percent != shown && (percent == 100 || percent % 2 == 0)) {
                                shown = percent
                                _downloads.update {
                                    it + (plugin.id to MarketDownload.Downloading(percent / 100f))
                                }
                            }
                        }
                    }
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                if (plugin.sha256.isNotBlank() && !hash.equals(plugin.sha256, ignoreCase = true)) {
                    temp.delete()
                    throw IOException("SHA-256 校验失败")
                }
                if (target.isFile) target.delete()
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                if (plugin.isModule) {
                    val installRes = moduleStore.install(target, plugin.sha256)
                    installRes.fold(
                        onSuccess = {
                            target.delete()
                            refreshInstalled()
                            _downloads.update { it - plugin.id }
                            viewModelScope.launch(Dispatchers.Main) {
                                onModulesChanged?.invoke()
                            }
                            AppLog.i("Market", "一键安装/升级完成 ${plugin.id} v${plugin.version} <- $sourceUrl")
                        },
                        onFailure = { err ->
                            target.delete()
                            _downloads.update {
                                it + (plugin.id to MarketDownload.Failed(err.message ?: "模块安装失败"))
                            }
                        },
                    )
                    return
                }
                _downloads.update {
                    it + (
                        plugin.id to MarketDownload.Ready(
                            file = target,
                            verified = plugin.sha256.isNotBlank(),
                        )
                        )
                }
                AppLog.i("Market", "下载完成 ${plugin.id} ($copied bytes) <- $sourceUrl")
                return
            } catch (error: Exception) {
                temp.delete()
                lastError = error
                AppLog.w("Market", "下载源失败 ${plugin.id} ($sourceUrl): ${error.message}")
            } finally {
                connection?.disconnect()
            }
        }
        _downloads.update {
            it + (plugin.id to MarketDownload.Failed(lastError?.message ?: "下载失败"))
        }
    }

    private fun downloadBundled(plugin: MarketPlugin, temp: File, target: File) {
        try {
            val assetName = plugin.url.removePrefix("asset://")
            context.assets.open(assetName).use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            }
            if (plugin.sha256.isNotBlank()) {
                val hash = sha256(temp)
                if (!hash.equals(plugin.sha256, ignoreCase = true)) {
                    temp.delete()
                    _downloads.update {
                        it + (plugin.id to MarketDownload.Failed("SHA-256 校验失败"))
                    }
                    return
                }
            }
            if (target.isFile) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            _downloads.update {
                it + (plugin.id to MarketDownload.Ready(
                    file = target,
                    verified = plugin.sha256.isNotBlank(),
                ))
            }
        } catch (error: Exception) {
            temp.delete()
            _downloads.update {
                it + (plugin.id to MarketDownload.Failed(error.message ?: "模块读取失败"))
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    companion object {
        private const val MAX_PARALLEL = 3
        private val REMOTE_CATALOGS = listOf(
            "https://gitee.com/PanSomeone/OpeningSchool/raw/main/market/catalog.json",
            "https://raw.githubusercontent.com/PanSomeone/OpeningSchool/main/market/catalog.json",
        )
        private const val ASSET_CATALOG = "market_catalog.json"
        private const val KEY_CACHE = "catalog_cache"
        private const val KEY_LAST_APP_VERSION_CODE = "last_app_version_code"

        fun compareSemver(a: String, b: String): Int {
            val pa = a.removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
            val pb = b.removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
            val len = maxOf(pa.size, pb.size)
            for (i in 0 until len) {
                val diff = (pa.getOrElse(i) { 0 }).compareTo(pb.getOrElse(i) { 0 })
                if (diff != 0) return diff
            }
            return 0
        }

        fun findUpdatableInstalledPlugins(
            catalog: List<MarketPlugin>,
            installedVersions: Map<String, String>,
        ): List<MarketPlugin> = catalog.filter { plugin ->
            if (!plugin.isModule) return@filter false
            val installedVersion = installedVersions[plugin.id] ?: return@filter false
            compareSemver(plugin.version, installedVersion) > 0
        }
    }
}
