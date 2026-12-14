package com.openschedule.plugin.hzau.mobility

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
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
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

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
        NativeScreen("bus", "实时校巴", "explore") { ctx -> buildBusScreen(ctx) },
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

    private data class BusStation(
        val id: Int,
        val name: String,
        val sort: Int,
        val lat: Double,
        val lng: Double,
    )

    private data class BusRoute(
        val id: Int,
        val name: String,
        val stations: List<BusStation>,
    )

    private data class LiveBus(
        val plate: String,
        val shortNo: String,
        val routeId: Int,
        val lat: Double,
        val lng: Double,
        val speedKmh: Double,
        val timeText: String,
    )

    private fun parseRoutes(arr: JSONArray?): List<BusRoute> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optInt("routeId", i + 1)
                val name = obj.optString("routeName").ifBlank { obj.optString("routeCode", "${id}号线") }
                val rawStations = obj.optJSONArray("routeStationVOS") ?: obj.optJSONArray("stations")
                val stations = buildList {
                    if (rawStations != null) {
                        for (j in 0 until rawStations.length()) {
                            val stObj = rawStations.optJSONObject(j)
                            if (stObj != null) {
                                val stName = stObj.optString("stationName").trim()
                                val lat = stObj.optDouble("latitude", Double.NaN)
                                val lng = stObj.optDouble("longitude", Double.NaN)
                                if (stName.isNotBlank() && !lat.isNaN() && !lng.isNaN() && lat > 1.0 && lng > 1.0) {
                                    add(
                                        BusStation(
                                            id = stObj.optInt("stationId", j),
                                            name = stName,
                                            sort = stObj.optInt("stationSort", j + 1),
                                            lat = lat,
                                            lng = lng,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }.sortedBy { it.sort }
                if (stations.isNotEmpty()) {
                    add(BusRoute(id = id, name = name, stations = stations))
                }
            }
        }
    }

    private fun parseVehicles(arr: JSONArray?): List<LiveBus> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val routeItem = arr.optJSONObject(i) ?: continue
                val fallbackRouteId = routeItem.optInt("routeId", -1)
                val positions = routeItem.optJSONArray("positions") ?: continue
                for (j in 0 until positions.length()) {
                    val p = positions.optJSONObject(j) ?: continue
                    val lat = p.optDouble("lat", p.optDouble("mlat", Double.NaN))
                    val lng = p.optDouble("lng", p.optDouble("mlng", Double.NaN))
                    if (lat.isNaN() || lng.isNaN() || lat < 1.0 || lng < 1.0) continue
                    val plate = p.optString("vi").ifBlank { "校巴#${j + 1}" }
                    val digits = Regex("\\d{2,4}$").find(plate)?.value ?: plate.takeLast(3)
                    val rawTm = p.optString("tm").trim()
                    val timeText = if (rawTm.contains("T")) rawTm.substringAfter("T").take(8) else rawTm.takeLast(8)
                    add(
                        LiveBus(
                            plate = plate,
                            shortNo = digits,
                            routeId = p.optInt("routeId", fallbackRouteId),
                            lat = lat,
                            lng = lng,
                            speedKmh = p.optDouble("speed", 0.0).coerceAtLeast(0.0),
                            timeText = timeText,
                        ),
                    )
                }
            }
        }
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    private fun estimateAlongRouteMeters(
        route: BusRoute,
        bus: LiveBus,
        targetStationIdx: Int,
    ): Pair<Int, Double> {
        val st = route.stations
        if (st.isEmpty()) return 0 to 0.0
        var nearestIdx = 0
        var nearestDist = Double.MAX_VALUE
        st.forEachIndexed { idx, s ->
            val d = haversineMeters(bus.lat, bus.lng, s.lat, s.lng)
            if (d < nearestDist) {
                nearestDist = d
                nearestIdx = idx
            }
        }
        if (nearestIdx == targetStationIdx) {
            return nearestIdx to nearestDist
        }
        var pathDist = nearestDist
        val n = st.size
        var cur = nearestIdx
        var steps = 0
        while (cur != targetStationIdx && steps < n) {
            val next = (cur + 1) % n
            pathDist += haversineMeters(st[cur].lat, st[cur].lng, st[next].lat, st[next].lng)
            cur = next
            steps++
        }
        return nearestIdx to pathDist
    }

    private fun buildBusScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var routes: List<BusRoute> = parseRoutes(
            host?.getString(KEY_CACHE_ROUTES, null)?.let { runCatching { JSONArray(it) }.getOrNull() },
        )
        var vehicles: List<LiveBus> = emptyList()
        var selectedRouteIdx = host?.getString(KEY_BUS_ROUTE_IDX, "0")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        var selectedStationName = host?.getString(KEY_BUS_STATION, "西大门").orEmpty()
        var lastUpdated = ""
        var statusMsg = ""
        var mapExpanded = false

        lateinit var render: () -> Unit

        fun load() {
            statusMsg = "正在同步校巴实时位置..."
            render()
            LiquidGlass.runAsync(
                work = {
                    val r = HzauPublicClient.getBusRoutes()
                    val v = runCatching { HzauPublicClient.getOnlineBuses() }.getOrElse { JSONArray() }
                    r to v
                },
                onSuccess = { (rArr, vArr) ->
                    val parsedRoutes = parseRoutes(rArr)
                    val parsedVehicles = parseVehicles(vArr)
                    routes = parsedRoutes
                    vehicles = parsedVehicles
                    lastUpdated = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
                    // 缓存含坐标的精简线路结构（约 6 KB，远低于 16 KB 上限）
                    val slim = JSONArray()
                    parsedRoutes.forEach { rt ->
                        val stArr = JSONArray()
                        rt.stations.forEach { s ->
                            stArr.put(
                                JSONObject()
                                    .put("stationId", s.id)
                                    .put("stationName", s.name)
                                    .put("stationSort", s.sort)
                                    .put("latitude", s.lat)
                                    .put("longitude", s.lng),
                            )
                        }
                        slim.put(
                            JSONObject()
                                .put("routeId", rt.id)
                                .put("routeName", rt.name)
                                .put("routeStationVOS", stArr),
                        )
                    }
                    LiquidGlass.safePut(host, KEY_CACHE_ROUTES, slim.toString())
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
            val greenFg = LiquidGlass.readableAccent(context, accentGreen)
            val blueFg = LiquidGlass.readableAccent(context, accentBlue)

            val topCard = LiquidGlass.card(context, padV = 12, bottomMarginDp = 10)
            val titleRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            titleRow.addView(
                LiquidGlass.text(context, "实时校巴", 16f, greenFg, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            titleRow.addView(
                LiquidGlass.pillButton(context, "刷新", accentGreen, primary = false) { load() },
            )
            topCard.addView(titleRow)

            if (routes.isNotEmpty()) {
                val safeRouteIdx = selectedRouteIdx.coerceIn(0, routes.lastIndex)
                selectedRouteIdx = safeRouteIdx
                val activeRoute = routes[safeRouteIdx]
                val stationNames = activeRoute.stations.map { it.name }
                val stIdx = stationNames.indexOf(selectedStationName).let { if (it >= 0) it else 0 }
                val targetStation = activeRoute.stations[stIdx]
                selectedStationName = targetStation.name

                topCard.addView(LiquidGlass.spacer(context, 8))
                topCard.addView(
                    LiquidGlass.chipRow(context, routes.map { it.name }, safeRouteIdx, accentGreen) { idx ->
                        selectedRouteIdx = idx
                        host?.putString(KEY_BUS_ROUTE_IDX, idx.toString())
                        render()
                    },
                )
                topCard.addView(LiquidGlass.spacer(context, 8))
                topCard.addView(
                    LiquidGlass.text(context, "候车站", 12f, LiquidGlass.textSecondary(context)),
                )
                topCard.addView(LiquidGlass.spacer(context, 4))
                topCard.addView(
                    LiquidGlass.dropdown(context, stationNames, stIdx) { idx ->
                        selectedStationName = stationNames[idx]
                        host?.putString(KEY_BUS_STATION, selectedStationName)
                        render()
                    },
                )
                if (statusMsg.isNotBlank()) {
                    topCard.addView(
                        LiquidGlass.text(context, statusMsg, 12f, LiquidGlass.textSecondary(context))
                            .apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) },
                    )
                }
                holder.addView(topCard)

                // 2. 预计到站英雄卡片（参考深绿高对比度卡片）
                val routeBuses = vehicles.filter { it.routeId == activeRoute.id }
                val busStats = routeBuses.map { bus ->
                    val (nearIdx, alongMeters) = estimateAlongRouteMeters(activeRoute, bus, stIdx)
                    val effSpeedMps = (if (bus.speedKmh >= 6.0) bus.speedKmh.coerceAtMost(28.0) else 15.0) / 3.6
                    val etaMin = (alongMeters / effSpeedMps / 60.0).roundToInt().coerceAtLeast(1)
                    val nearDist = haversineMeters(
                        bus.lat,
                        bus.lng,
                        activeRoute.stations[nearIdx].lat,
                        activeRoute.stations[nearIdx].lng,
                    ).roundToInt()
                    Triple(bus, nearIdx to nearDist, alongMeters to etaMin)
                }.sortedBy { it.third.first }

                val etaCard = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = GradientDrawable().apply {
                        cornerRadius = LiquidGlass.dpF(context, 18f)
                        setColor(Color.parseColor("#236634"))
                    }
                    setPadding(
                        LiquidGlass.dp(context, 16),
                        LiquidGlass.dp(context, 14),
                        LiquidGlass.dp(context, 16),
                        LiquidGlass.dp(context, 14),
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = LiquidGlass.dp(context, 10) }
                }
                etaCard.addView(
                    LiquidGlass.text(context, "预计到站 · 本机估算", 12.5f, Color.parseColor("#DCFCE7")),
                )
                val best = busStats.firstOrNull()
                if (best != null) {
                    val (bus, _, distEta) = best
                    val (alongMeters, etaMin) = distEta
                    val etaHeadline = if (alongMeters < 140.0) "即将进站" else "约 $etaMin 分钟"
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.BOTTOM
                        setPadding(0, LiquidGlass.dp(context, 4), 0, LiquidGlass.dp(context, 4))
                    }
                    row.addView(LiquidGlass.text(context, etaHeadline, 25f, Color.WHITE, bold = true))
                    row.addView(
                        LiquidGlass.text(
                            context,
                            "   ${bus.plate} → ${targetStation.name}",
                            13.5f,
                            Color.parseColor("#E2FBE8"),
                            bold = true,
                        ),
                    )
                    etaCard.addView(row)
                    val upd = if (lastUpdated.isNotBlank()) " · $lastUpdated 更新" else ""
                    etaCard.addView(
                        LiquidGlass.text(
                            context,
                            "${routeBuses.size} 辆有近期定位$upd",
                            12f,
                            Color.parseColor("#BBF7D0"),
                        ),
                    )
                } else {
                    etaCard.addView(
                        LiquidGlass.text(context, "暂无在线运营校巴", 20f, Color.WHITE, bold = true)
                            .apply { setPadding(0, LiquidGlass.dp(context, 4), 0, LiquidGlass.dp(context, 4)) },
                    )
                    val allOnline = vehicles.size
                    val hint = if (allOnline > 0) {
                        "全校其他线路共 $allOnline 辆在线，可切换上方线路查看"
                    } else {
                        "当前时段暂无车辆发车或定位上报"
                    }
                    etaCard.addView(LiquidGlass.text(context, hint, 12f, Color.parseColor("#BBF7D0")))
                }
                holder.addView(etaCard)

                // 3. 原生交互线路与实时车辆 Canvas 地图（支持点击切站 + 双指缩放拖动）
                val mapFrame = FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        LiquidGlass.dp(context, if (mapExpanded) 410 else 270),
                    ).apply { bottomMargin = LiquidGlass.dp(context, 6) }
                    background = GradientDrawable().apply {
                        cornerRadius = LiquidGlass.dpF(context, 18f)
                        setColor(if (LiquidGlass.isDark(context)) Color.parseColor("#1E2430") else Color.parseColor("#EEF2F6"))
                        setStroke(
                            LiquidGlass.dp(context, 1).coerceAtLeast(1),
                            if (LiquidGlass.isDark(context)) Color.parseColor("#38FFFFFF") else Color.parseColor("#24000000"),
                        )
                    }
                    clipToOutline = true
                }
                val mapView = BusRouteMapView(
                    context = context,
                    route = activeRoute,
                    selectedStationIdx = stIdx,
                    buses = routeBuses,
                    dark = LiquidGlass.isDark(context),
                    onSelectStation = { idx ->
                        selectedStationName = activeRoute.stations[idx].name
                        host?.putString(KEY_BUS_STATION, selectedStationName)
                        render()
                    },
                )
                mapFrame.addView(
                    mapView,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
                val ctrlRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, LiquidGlass.dp(context, 8), LiquidGlass.dp(context, 8), 0)
                }
                ctrlRow.addView(
                    LiquidGlass.badge(context, if (mapExpanded) "收起" else "放大", accentGreen).apply {
                        setOnClickListener {
                            mapExpanded = !mapExpanded
                            render()
                        }
                    },
                )
                ctrlRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 6), 1) })
                ctrlRow.addView(
                    LiquidGlass.badge(context, "复位", accentBlue).apply {
                        setOnClickListener { mapView.resetTransform() }
                    },
                )
                mapFrame.addView(
                    ctrlRow,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP or Gravity.END,
                    ),
                )
                holder.addView(mapFrame)
                holder.addView(
                    LiquidGlass.text(
                        context,
                        "橙色为候车站 · 点站点切换，双指缩放拖动。连线示意站序。",
                        11.5f,
                        LiquidGlass.textSecondary(context),
                    ).apply { setPadding(LiquidGlass.dp(context, 4), 0, 0, LiquidGlass.dp(context, 8)) },
                )

                // 4. 车辆实时位置明细
                if (busStats.isNotEmpty()) {
                    holder.addView(LiquidGlass.sectionTitle(context, "车辆位置 (${busStats.size})"))
                    val vCard = LiquidGlass.card(context, padV = 12, bottomMarginDp = 10)
                    busStats.forEachIndexed { idx, (bus, nearInfo, _) ->
                        if (idx > 0) vCard.addView(LiquidGlass.divider(context))
                        val nearStation = activeRoute.stations[nearInfo.first]
                        val row = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                        }
                        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                        col.addView(
                            LiquidGlass.text(
                                context,
                                "${bus.plate} · ${nearStation.name}附近",
                                14.5f,
                                bold = true,
                            ),
                        )
                        val tmPart = if (bus.timeText.isNotBlank()) " · 定位 ${bus.timeText}" else ""
                        col.addView(
                            LiquidGlass.text(
                                context,
                                "距站点直线约 ${nearInfo.second} 米 · ${"%.0f".format(bus.speedKmh)} km/h$tmPart",
                                12f,
                                LiquidGlass.textSecondary(context),
                            ),
                        )
                        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        row.addView(LiquidGlass.badge(context, bus.shortNo, accentGreen))
                        vCard.addView(row)
                    }
                    holder.addView(vCard)
                }

                // 5. 沿途站点（可点击切换候车站）
                val busNearSet = busStats.map { it.second.first }.toSet()
                holder.addView(LiquidGlass.sectionTitle(context, "沿途站点 · ${activeRoute.stations.size} 站"))
                val stCard = LiquidGlass.card(context, padV = 10, bottomMarginDp = 10)
                activeRoute.stations.forEachIndexed { idx, s ->
                    if (idx > 0) stCard.addView(LiquidGlass.divider(context))
                    val isTarget = idx == stIdx
                    val hasBus = idx in busNearSet
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, LiquidGlass.dp(context, 4), 0, LiquidGlass.dp(context, 4))
                        setOnClickListener {
                            selectedStationName = s.name
                            host?.putString(KEY_BUS_STATION, selectedStationName)
                            render()
                        }
                    }
                    row.addView(
                        LiquidGlass.text(
                            context,
                            "${idx + 1}. ${s.name}",
                            14f,
                            if (isTarget) LiquidGlass.readableAccent(context, accentAmber) else LiquidGlass.textPrimary(context),
                            bold = isTarget || hasBus,
                        ),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    if (hasBus) {
                        row.addView(LiquidGlass.badge(context, "车在附近", accentGreen))
                    }
                    if (isTarget) {
                        if (hasBus) {
                            row.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 6), 1) })
                        }
                        row.addView(LiquidGlass.badge(context, "候车站", accentAmber))
                    }
                    stCard.addView(row)
                }
                holder.addView(stCard)
            } else {
                if (statusMsg.isNotBlank()) {
                    topCard.addView(
                        LiquidGlass.text(context, statusMsg, 12.5f, LiquidGlass.textSecondary(context))
                            .apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) },
                    )
                }
                holder.addView(topCard)
            }

            val footRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            footRow.addView(
                LiquidGlass.pillButton(context, "打开官方原版地图", blueFg, primary = false) {
                    LiquidGlass.openUrl(context, "https://car.hzau.edu.cn/passenger/pages/map")
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            holder.addView(footRow)
        }

        render()
        load()
        root.addView(holder)
        return root
    }

    private inner class BusRouteMapView(
        context: Context,
        private val route: BusRoute,
        private val selectedStationIdx: Int,
        private val buses: List<LiveBus>,
        private val dark: Boolean,
        private val onSelectStation: (Int) -> Unit,
    ) : View(context) {

        private var scaleFactor = 1f
        private var panX = 0f
        private var panY = 0f
        private var lastTouchX = 0f
        private var lastTouchY = 0f
        private var downX = 0f
        private var downY = 0f
        private var moved = false
        private val projectedStations = mutableListOf<Pair<Float, Float>>()

        private val scaleDetector = ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    scaleFactor = (scaleFactor * detector.scaleFactor).coerceIn(0.85f, 4.0f)
                    invalidate()
                    return true
                }
            },
        )

        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#2A3344") else Color.parseColor("#D5DCE4")
            strokeWidth = LiquidGlass.dpF(context, 1f)
        }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2563EB")
            style = Paint.Style.STROKE
            strokeWidth = LiquidGlass.dpF(context, 3.2f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val stationFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        private val stationStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2563EB")
            style = Paint.Style.STROKE
            strokeWidth = LiquidGlass.dpF(context, 2.4f)
        }
        private val selectedFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EA580C")
            style = Paint.Style.FILL
        }
        private val selectedRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = LiquidGlass.dpF(context, 3f)
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#E2E8F0") else Color.parseColor("#1E293B")
            textSize = LiquidGlass.dpF(context, 10.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        private val busBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#14532D")
            style = Paint.Style.FILL
        }
        private val busBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = LiquidGlass.dpF(context, 1.5f)
        }
        private val busTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = LiquidGlass.dpF(context, 11f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }

        fun resetTransform() {
            scaleFactor = 1f
            panX = 0f
            panY = 0f
            invalidate()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            parent?.requestDisallowInterceptTouchEvent(true)
            scaleDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    lastTouchX = event.x
                    lastTouchY = event.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!scaleDetector.isInProgress && event.pointerCount == 1) {
                        val dx = event.x - lastTouchX
                        val dy = event.y - lastTouchY
                        if (hypot((event.x - downX).toDouble(), (event.y - downY).toDouble()) > LiquidGlass.dp(context, 8)) {
                            moved = true
                        }
                        panX += dx
                        panY += dy
                        lastTouchX = event.x
                        lastTouchY = event.y
                        invalidate()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved && !scaleDetector.isInProgress) {
                        val hitRadius = LiquidGlass.dpF(context, 24f)
                        var hitIdx = -1
                        var bestD = hitRadius
                        projectedStations.forEachIndexed { idx, (sx, sy) ->
                            val d = hypot((event.x - sx).toDouble(), (event.y - sy).toDouble()).toFloat()
                            if (d < bestD) {
                                bestD = d
                                hitIdx = idx
                            }
                        }
                        if (hitIdx >= 0) {
                            onSelectStation(hitIdx)
                        }
                    }
                }
            }
            return true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            // 地图网格线
            val step = LiquidGlass.dpF(context, 42f)
            var gx = step
            while (gx < w) {
                canvas.drawLine(gx, 0f, gx, h, gridPaint)
                gx += step
            }
            var gy = step
            while (gy < h) {
                canvas.drawLine(0f, gy, w, gy, gridPaint)
                gy += step
            }

            val allLats = route.stations.map { it.lat } + buses.map { it.lat }
            val allLngs = route.stations.map { it.lng } + buses.map { it.lng }
            if (allLats.isEmpty()) return

            val minLat = allLats.minOrNull() ?: return
            val maxLat = allLats.maxOrNull() ?: return
            val minLng = allLngs.minOrNull() ?: return
            val maxLng = allLngs.maxOrNull() ?: return
            val latSpan = (maxLat - minLat).coerceAtLeast(0.002)
            val lngSpan = (maxLng - minLng).coerceAtLeast(0.002)
            val pad = LiquidGlass.dpF(context, 38f)
            val usableW = (w - pad * 2).coerceAtLeast(40f)
            val usableH = (h - pad * 2).coerceAtLeast(40f)

            fun project(lat: Double, lng: Double): Pair<Float, Float> {
                val nx = ((lng - minLng) / lngSpan).toFloat()
                val ny = 1f - ((lat - minLat) / latSpan).toFloat()
                val bx = pad + nx * usableW
                val by = pad + ny * usableH
                val sx = (bx - w / 2f) * scaleFactor + w / 2f + panX
                val sy = (by - h / 2f) * scaleFactor + h / 2f + panY
                return sx to sy
            }

            projectedStations.clear()
            val path = Path()
            route.stations.forEachIndexed { idx, s ->
                val (sx, sy) = project(s.lat, s.lng)
                projectedStations += sx to sy
                if (idx == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
            }
            canvas.drawPath(path, linePaint)

            // 站点圆点与关键站名
            val rNormal = LiquidGlass.dpF(context, 5.5f)
            val rSel = LiquidGlass.dpF(context, 9.5f)
            val placedLabels = mutableListOf<Pair<Float, Float>>()
            route.stations.forEachIndexed { idx, s ->
                val (sx, sy) = projectedStations[idx]
                if (idx == selectedStationIdx) {
                    canvas.drawCircle(sx, sy, rSel, selectedFill)
                    canvas.drawCircle(sx, sy, rSel, selectedRing)
                    canvas.drawText(s.name, sx, sy - rSel - LiquidGlass.dpF(context, 5f), labelPaint)
                    placedLabels += sx to sy
                } else {
                    canvas.drawCircle(sx, sy, rNormal, stationFill)
                    canvas.drawCircle(sx, sy, rNormal, stationStroke)
                    val tooClose = placedLabels.any { (px, py) ->
                        hypot((sx - px).toDouble(), (sy - py).toDouble()) < LiquidGlass.dpF(context, 54f)
                    }
                    if (!tooClose && (idx == 0 || idx == route.stations.lastIndex || idx % 2 == 0)) {
                        canvas.drawText(s.name, sx, sy + rNormal + LiquidGlass.dpF(context, 12f), labelPaint)
                        placedLabels += sx to sy
                    }
                }
            }

            // 在线车辆胶囊标记
            buses.forEach { bus ->
                val (bx, by) = project(bus.lat, bus.lng)
                val tag = "车 ${bus.shortNo}"
                val tw = busTextPaint.measureText(tag) + LiquidGlass.dpF(context, 16f)
                val th = LiquidGlass.dpF(context, 22f)
                val rect = RectF(bx - tw / 2f, by - th - LiquidGlass.dpF(context, 4f), bx + tw / 2f, by - LiquidGlass.dpF(context, 4f))
                val rad = th / 2f
                canvas.drawRoundRect(rect, rad, rad, busBgPaint)
                canvas.drawRoundRect(rect, rad, rad, busBorderPaint)
                val fm = busTextPaint.fontMetrics
                val textY = rect.centerY() - (fm.ascent + fm.descent) / 2f
                canvas.drawText(tag, rect.centerX(), textY, busTextPaint)
            }
        }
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
        private const val KEY_BUS_ROUTE_IDX = "bus_route_idx"
        private const val KEY_BUS_STATION = "bus_station_name"
    }
}
