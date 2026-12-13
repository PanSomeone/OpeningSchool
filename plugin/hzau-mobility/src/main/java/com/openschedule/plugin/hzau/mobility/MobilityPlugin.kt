package com.openschedule.plugin.hzau.mobility

import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.openschedule.plugin.hzau.shared.HzauParsers
import com.openschedule.plugin.hzau.shared.HzauPublicClient
import com.openschedule.plugin.hzau.shared.LiquidGlass
import com.openschedule.plugin.sdk.HostPlugin
import com.openschedule.plugin.sdk.NativeScreen
import com.openschedule.plugin.sdk.NativeWidget
import com.openschedule.plugin.sdk.PluginHost
import org.json.JSONArray
import org.json.JSONObject

/**
 * 华农「校巴与充电桩」原生液态玻璃插件。
 * 修复原版本因缓存包含完整 ports 明细超出 16 KB 上限导致的闪退，
 * 并直观展示各区域充电桩空余数量与智慧校巴线路。
 */
class MobilityPlugin : HostPlugin {

    private var host: PluginHost? = null
    private val accentTeal = Color.parseColor("#0D9488")
    private val accentBlue = Color.parseColor("#0071E3")
    private val accentGreen = Color.parseColor("#16A34A")
    private val accentAmber = Color.parseColor("#D97706")
    private val accentRed = Color.parseColor("#FF3B30")

    private val chargerAreas = listOf("已关注", "全部", "博园", "荟园", "南苑", "东区", "西苑")

    override fun onCreate(host: PluginHost) {
        this.host = host
    }

    override fun onDestroy() {
        host = null
    }

    override fun screens(): List<NativeScreen> = listOf(
        NativeScreen("chargers", "充电桩", "bolt") { ctx -> buildChargerScreen(ctx) },
        NativeScreen("bus", "智慧校巴", "explore") { ctx -> buildBusScreen(ctx) },
        NativeScreen("bus_map", "校巴地图", "map") { ctx -> buildBusMapScreen(ctx) },
    )

    override fun widgets(): List<NativeWidget> = listOf(
        NativeWidget("charger_quick", "关注充电桩", "bolt", columns = 1, rows = 1) { ctx ->
            buildChargerWidget(ctx)
        },
    )

    private fun readFavorites(): MutableSet<String> {
        val raw = host?.getString(KEY_FAV_STATIONS, "[]").orEmpty()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return linkedSetOf()
        return linkedSetOf<String>().apply {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotBlank()) add(s)
            }
        }
    }

    private fun saveFavorites(favs: Set<String>) {
        val arr = JSONArray()
        favs.forEach { arr.put(it) }
        host?.putString(KEY_FAV_STATIONS, arr.toString())
    }

    private fun stationKey(d: JSONObject): String =
        d.optString("name").ifBlank { d.optString("group") }.trim()

    private fun updateFavoriteSummary(devices: JSONArray?, favs: Set<String>) {
        if (favs.isEmpty() || devices == null) {
            if (favs.isEmpty()) {
                host?.putString(
                    KEY_FAV_SUMMARY,
                    JSONObject().put("count", 0).put("free_ports", 0).put("total_ports", 0).put("label", "").toString(),
                )
            }
            return
        }
        val matched = (0 until devices.length())
            .mapNotNull { devices.optJSONObject(it) }
            .filter { stationKey(it) in favs }
        if (matched.isEmpty()) return
        val freeSum = matched.sumOf { it.optInt("free", 0) }
        val totalSum = matched.sumOf { it.optInt("count", 0) }
        val label = if (matched.size == 1) {
            stationKey(matched.first()).take(8)
        } else {
            "关注${matched.size}桩"
        }
        val summary = JSONObject()
            .put("count", matched.size)
            .put("free_ports", freeSum)
            .put("total_ports", totalSum)
            .put("label", label)
        host?.putString(KEY_FAV_SUMMARY, summary.toString())
    }

    private fun buildChargerScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var favorites = readFavorites()
        val defaultArea = if (favorites.isNotEmpty()) "已关注" else "博园"
        var selectedAreaIdx = chargerAreas.indexOf(host?.getString(KEY_AREA, defaultArea)).coerceAtLeast(0)
        var lastPayload: JSONObject? = host?.getString(KEY_CACHE_CHARGER, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        var statusMsg = ""

        lateinit var render: () -> Unit

        fun load(areaIdx: Int) {
            val area = chargerAreas[areaIdx]
            val kw = if (area == "已关注" || area == "全部") "" else area
            statusMsg = "正在查询..."
            render()
            LiquidGlass.runAsync(
                work = {
                    val raw = HzauPublicClient.getChargerStatus(kw)
                    HzauParsers.compactChargerPayload(raw)
                },
                onSuccess = { slim ->
                    lastPayload = slim
                    LiquidGlass.safePut(host, KEY_CACHE_CHARGER, slim.toString())
                    host?.putString(KEY_AREA, area)
                    if (kw.isEmpty()) {
                        updateFavoriteSummary(slim.optJSONArray("devices"), favorites)
                    } else {
                        // Also refresh summary against full device status in background if favorites exist
                        val devicesInArea = slim.optJSONArray("devices")
                        updateFavoriteSummary(devicesInArea, favorites)
                    }
                    statusMsg = ""
                    render()
                },
                onError = { err ->
                    statusMsg = "查询失败：${err.message}"
                    render()
                },
            )
        }

        render = {
            holder.removeAllViews()
            val data = lastPayload
            val devices = data?.optJSONArray("devices")
            val allList = if (devices != null) {
                (0 until devices.length()).mapNotNull { devices.optJSONObject(it) }
            } else {
                emptyList()
            }
            val selectedArea = chargerAreas[selectedAreaIdx]
            val shownList = if (selectedArea == "已关注") {
                allList.filter { stationKey(it) in favorites }
            } else {
                allList
            }.sortedWith(
                compareByDescending<JSONObject> { stationKey(it) in favorites }
                    .thenByDescending { it.optInt("free", 0) },
            )

            val totalPorts = shownList.sumOf { it.optInt("count", 0) }
            val freePorts = shownList.sumOf { it.optInt("free", 0) }
            val deviceCount = shownList.size
            val tealFg = LiquidGlass.readableAccent(context, accentTeal)

            val hero = LiquidGlass.card(context, tintColor = accentTeal)
            val headRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            headRow.addView(
                LiquidGlass.text(context, "充电桩 · $selectedArea", 15f, tealFg, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            headRow.addView(LiquidGlass.badge(context, "$deviceCount 站 · 已关注 ${favorites.size}", accentTeal))
            hero.addView(headRow)
            hero.addView(LiquidGlass.spacer(context, 8))
            hero.addView(
                LiquidGlass.metricGrid(
                    context,
                    listOf(
                        Triple("空余", if (data != null) "$freePorts" else "--", accentGreen),
                        Triple("总孔", if (data != null) "$totalPorts" else "--", accentBlue),
                        Triple("站点", if (data != null) "$deviceCount" else "--", accentTeal),
                    ),
                ),
            )
            hero.addView(LiquidGlass.spacer(context, 10))
            hero.addView(
                LiquidGlass.chipRow(context, chargerAreas, selectedAreaIdx, accentTeal) { idx ->
                    selectedAreaIdx = idx
                    load(idx)
                },
            )
            if (statusMsg.isNotBlank()) {
                hero.addView(LiquidGlass.text(context, statusMsg, 12.5f, LiquidGlass.textSecondary(context)))
            }
            hero.addView(LiquidGlass.spacer(context, 6))
            hero.addView(LiquidGlass.pillButton(context, "刷新空位", accentTeal) { load(selectedAreaIdx) })
            holder.addView(hero)

            if (selectedArea == "已关注" && favorites.isEmpty()) {
                val empty = LiquidGlass.card(context)
                empty.addView(
                    LiquidGlass.text(
                        context,
                        "还没有关注的充电桩。切换到「全部」或对应园区，点按站点右侧「☆ 关注」即可固定置顶并在主页/桌面小组件仅显示关注站点。",
                        13.5f,
                        LiquidGlass.textSecondary(context),
                    ),
                )
                holder.addView(empty)
            } else if (shownList.isNotEmpty()) {
                shownList.take(50).forEach { d ->
                    val key = stationKey(d)
                    val isFav = key in favorites
                    val count = d.optInt("count", 0).coerceAtLeast(1)
                    val free = d.optInt("free", 0)
                    val ratio = (free.toFloat() / count.toFloat()).coerceIn(0f, 1f)
                    val color = when {
                        free == 0 -> accentRed
                        free <= 2 -> accentAmber
                        else -> accentGreen
                    }
                    val card = LiquidGlass.card(
                        context,
                        padV = 11,
                        bottomMarginDp = 8,
                        tintColor = if (isFav) accentTeal else null,
                    )
                    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    val left = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    left.addView(LiquidGlass.text(context, key, 14.5f, bold = true))
                    left.addView(LiquidGlass.text(context, d.optString("group"), 12f, LiquidGlass.textSecondary(context)))
                    row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    row.addView(LiquidGlass.badge(context, "空余 $free / $count", color))
                    row.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 6), 1) })
                    val favBtn = LiquidGlass.badge(
                        context,
                        if (isFav) "★ 已关注" else "☆ 关注",
                        if (isFav) accentTeal else accentBlue,
                    ).apply {
                        setOnClickListener {
                            favorites = favorites.toMutableSet().apply {
                                if (isFav) remove(key) else add(key)
                            }
                            saveFavorites(favorites)
                            updateFavoriteSummary(devices, favorites)
                            render()
                        }
                    }
                    row.addView(favBtn)
                    card.addView(row)
                    card.addView(LiquidGlass.spacer(context, 6))
                    card.addView(LiquidGlass.progressBar(context, ratio, color))
                    holder.addView(card)
                }
            }
        }

        render()
        load(selectedAreaIdx)
        root.addView(holder)
        return root
    }

    private fun buildBusScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var routes: JSONArray? = host?.getString(KEY_CACHE_ROUTES, null)?.let { runCatching { JSONArray(it) }.getOrNull() }
        var vehicles: JSONArray? = null
        var showInlineMap = false
        var statusMsg = ""

        lateinit var render: () -> Unit

        fun load() {
            statusMsg = "同步校巴数据..."
            render()
            LiquidGlass.runAsync(
                work = {
                    val r = HzauPublicClient.getBusRoutes()
                    val v = runCatching { HzauPublicClient.getOnlineBuses() }.getOrElse { JSONArray() }
                    r to v
                },
                onSuccess = { (r, v) ->
                    routes = r
                    vehicles = v
                    // 仅缓存精简线路名称与站点，避免大 JSON 溢出
                    val slim = JSONArray()
                    for (i in 0 until r.length()) {
                        val obj = r.optJSONObject(i) ?: continue
                        val stNames = JSONArray()
                        val rawStations = obj.optJSONArray("routeStationVOS")
                        if (rawStations != null) {
                            for (j in 0 until rawStations.length()) {
                                rawStations.optJSONObject(j)?.optString("stationName")?.takeIf { it.isNotBlank() }?.let {
                                    stNames.put(it)
                                }
                            }
                        }
                        slim.put(JSONObject().put("routeName", obj.optString("routeName")).put("stations", stNames))
                    }
                    LiquidGlass.safePut(host, KEY_CACHE_ROUTES, slim.toString())
                    routes = slim
                    statusMsg = ""
                    render()
                },
                onError = { err ->
                    statusMsg = "同步失败：${err.message}"
                    render()
                },
            )
        }

        render = {
            holder.removeAllViews()
            val blueFg = LiquidGlass.readableAccent(context, accentBlue)
            val hero = LiquidGlass.card(context, tintColor = accentBlue)
            hero.addView(LiquidGlass.text(context, "华农智慧校巴", 15.5f, blueFg, bold = true))
            if (statusMsg.isNotBlank()) {
                hero.addView(
                    LiquidGlass.text(context, statusMsg, 12.5f, LiquidGlass.textSecondary(context))
                        .apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
                )
            }
            hero.addView(LiquidGlass.spacer(context, 10))
            val btnRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            btnRow.addView(
                LiquidGlass.pillButton(context, "刷新位置", accentBlue) { load() },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            btnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 8), 1) })
            btnRow.addView(
                LiquidGlass.pillButton(context, if (showInlineMap) "收起地图" else "应用内实时地图", accentTeal, primary = false) {
                    showInlineMap = !showInlineMap
                    render()
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            hero.addView(btnRow)
            holder.addView(hero)

            if (showInlineMap) {
                val mapCard = LiquidGlass.card(context, padH = 6, padV = 6, bottomMarginDp = 10)
                mapCard.addView(
                    LiquidGlass.embeddedWebView(
                        context,
                        "https://car.hzau.edu.cn/passenger/pages/map",
                        heightDp = 420,
                    ),
                )
                holder.addView(mapCard)
            }

            val vArr = vehicles
            if (vArr != null && vArr.length() > 0) {
                holder.addView(LiquidGlass.sectionTitle(context, "在线车辆"))
                val vCard = LiquidGlass.card(context)
                var shown = 0
                for (i in 0 until vArr.length()) {
                    val item = vArr.optJSONObject(i) ?: continue
                    val positions = item.optJSONArray("positions")
                    if (positions != null && positions.length() > 0) {
                        for (j in 0 until positions.length().coerceAtMost(12)) {
                            val p = positions.optJSONObject(j) ?: continue
                            if (shown > 0) vCard.addView(LiquidGlass.divider(context))
                            val plate = p.optString("vi").ifBlank { "校巴 #${j + 1}" }
                            val speed = p.optDouble("speed", 0.0)
                            vCard.addView(LiquidGlass.text(context, "$plate · ${"%.0f".format(speed)} km/h", 14f, bold = true))
                            shown++
                        }
                    }
                }
                if (shown == 0) {
                    vCard.addView(LiquidGlass.text(context, "当前无在线运营校巴", 13.5f, LiquidGlass.textSecondary(context)))
                }
                holder.addView(vCard)
            }

            val rArr = routes
            if (rArr != null && rArr.length() > 0) {
                holder.addView(LiquidGlass.sectionTitle(context, "校巴线路"))
                for (i in 0 until rArr.length()) {
                    val r = rArr.optJSONObject(i) ?: continue
                    val card = LiquidGlass.card(context, padV = 12, bottomMarginDp = 8)
                    val title = r.optString("routeName").ifBlank { "线路 ${r.optString("routeCode")}" }
                    card.addView(LiquidGlass.text(context, title, 15f, blueFg, bold = true))
                    val stationsCompact = r.optJSONArray("stations")
                    val names = if (stationsCompact != null) {
                        (0 until stationsCompact.length()).map { stationsCompact.optString(it) }.filter { it.isNotBlank() }
                    } else {
                        val rawStations = r.optJSONArray("routeStationVOS")
                        if (rawStations != null) {
                            (0 until rawStations.length()).mapNotNull {
                                rawStations.optJSONObject(it)?.optString("stationName")?.takeIf { s -> s.isNotBlank() }
                            }
                        } else emptyList()
                    }
                    if (names.isNotEmpty()) {
                        card.addView(
                            LiquidGlass.text(context, names.joinToString(" → "), 12.5f, LiquidGlass.textSecondary(context))
                                .apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
                        )
                    }
                    holder.addView(card)
                }
            }
        }

        render()
        load()
        root.addView(holder)
        return root
    }

    private fun buildBusMapScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val tealFg = LiquidGlass.readableAccent(context, accentTeal)
        val hero = LiquidGlass.card(context, tintColor = accentTeal)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(
            LiquidGlass.text(context, "华农校巴实时位置地图", 15.5f, tealFg, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        val mapCard = LiquidGlass.card(context, padH = 6, padV = 6, bottomMarginDp = 10)
        fun reloadMap() {
            mapCard.removeAllViews()
            mapCard.addView(
                LiquidGlass.embeddedWebView(
                    context,
                    "https://car.hzau.edu.cn/passenger/pages/map",
                    heightDp = 560,
                ),
            )
        }
        row.addView(LiquidGlass.pillButton(context, "刷新地图", accentTeal, primary = false) { reloadMap() })
        hero.addView(row)
        holder.addView(hero)
        reloadMap()
        holder.addView(mapCard)
        root.addView(holder)
        return root
    }

    // ---------------------------------------------------------------- 主页直观组件：仅显示已关注充电桩空余总数

    private fun buildChargerWidget(context: Context): View {
        val summary = host?.getString(KEY_FAV_SUMMARY, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        val favCount = summary?.optInt("count", 0) ?: 0
        if (favCount > 0) {
            val free = summary?.optInt("free_ports", 0) ?: 0
            val total = summary?.optInt("total_ports", 0) ?: 0
            val label = summary?.optString("label").orEmpty().ifBlank { "关注${favCount}桩" }
            val fg = LiquidGlass.readableAccent(context, if (free == 0) accentRed else accentTeal)
            return LiquidGlass.unifiedWidget(
                context = context,
                title = label,
                value = "$free 空余",
                subtitle = "共 $total 孔",
                accentColor = accentTeal,
                valueColor = fg,
            )
        }
        return LiquidGlass.unifiedWidget(
            context = context,
            title = "关注充电桩",
            value = "未关注",
            subtitle = "进入页内关注站点",
            accentColor = accentTeal,
            valueColor = LiquidGlass.textSecondary(context),
        )
    }

    companion object {
        private const val KEY_AREA = "charger_area"
        private const val KEY_CACHE_CHARGER = "cache_charger"
        private const val KEY_CACHE_ROUTES = "cache_bus_routes"
        private const val KEY_FAV_STATIONS = "fav_stations"
        private const val KEY_FAV_SUMMARY = "fav_charger_summary"
    }
}
