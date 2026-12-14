package com.openschedule.plugin.hzau.mobility

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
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
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Collections
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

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
        val headingDeg: Double,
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
                                val stName = stObj.optString("stationName")
                                    .trim()
                                    .replace(Regex("\\s+"), " ")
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
                    val heading = p.optDouble("directionDegree", Double.NaN)
                        .takeIf { !it.isNaN() } ?: -1.0
                    add(
                        LiveBus(
                            plate = plate,
                            shortNo = digits,
                            routeId = p.optInt("routeId", fallbackRouteId),
                            lat = lat,
                            lng = lng,
                            speedKmh = p.optDouble("speed", 0.0).coerceAtLeast(0.0),
                            headingDeg = heading,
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

        // 结合车速与航向角判断正向/返程，使到站估算更贴合校园往返线路
        var stepDir = if (targetStationIdx >= nearestIdx) 1 else -1
        if (bus.speedKmh >= 3.0 && bus.headingDeg >= 0.0) {
            val hRad = Math.toRadians(bus.headingDeg)
            val hx = sin(hRad)
            val hy = cos(hRad)
            val cosLat = cos(Math.toRadians(bus.lat))
            val fwdDot = if (nearestIdx < st.lastIndex) {
                val dx = (st[nearestIdx + 1].lng - st[nearestIdx].lng) * cosLat
                val dy = st[nearestIdx + 1].lat - st[nearestIdx].lat
                val len = hypot(dx, dy).coerceAtLeast(1e-9)
                (dx * hx + dy * hy) / len
            } else {
                -2.0
            }
            val revDot = if (nearestIdx > 0) {
                val dx = (st[nearestIdx - 1].lng - st[nearestIdx].lng) * cosLat
                val dy = st[nearestIdx - 1].lat - st[nearestIdx].lat
                val len = hypot(dx, dy).coerceAtLeast(1e-9)
                (dx * hx + dy * hy) / len
            } else {
                -2.0
            }
            if (fwdDot > revDot && fwdDot > 0.15) stepDir = 1
            else if (revDot > fwdDot && revDot > 0.15) stepDir = -1
        }

        var pathDist = nearestDist
        var cur = nearestIdx
        var dir = stepDir
        var guard = 0
        val maxSteps = st.size * 2 + 2
        while (cur != targetStationIdx && guard++ < maxSteps) {
            var next = cur + dir
            if (next < 0 || next > st.lastIndex) {
                dir = -dir
                next = (cur + dir).coerceIn(0, st.lastIndex)
            }
            pathDist += haversineMeters(st[cur].lat, st[cur].lng, st[next].lat, st[next].lng)
            cur = next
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
        var savedMapRouteId = -1
        var savedMapScale = 1f
        var savedMapPanX = 0f
        var savedMapPanY = 0f
        var isAttached = true

        val mainHandler = Handler(Looper.getMainLooper())
        lateinit var render: () -> Unit

        fun load(silent: Boolean = false) {
            if (!silent) {
                statusMsg = "正在同步校巴实时位置..."
                render()
            }
            LiquidGlass.runAsync(
                work = {
                    val r = if (routes.isEmpty() || !silent) {
                        HzauPublicClient.getBusRoutes()
                    } else {
                        null
                    }
                    val v = runCatching { HzauPublicClient.getOnlineBuses() }.getOrElse { JSONArray() }
                    r to v
                },
                onSuccess = { (rArr, vArr) ->
                    if (!isAttached) return@runAsync
                    if (rArr != null) {
                        val parsedRoutes = parseRoutes(rArr)
                        if (parsedRoutes.isNotEmpty()) {
                            routes = parsedRoutes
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
                        }
                    }
                    vehicles = parseVehicles(vArr)
                    lastUpdated = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
                    statusMsg = ""
                    render()
                },
                onError = { err ->
                    if (!isAttached) return@runAsync
                    if (!silent) {
                        statusMsg = "同步失败：${err.message}"
                        render()
                    }
                },
            )
        }

        val autoRefreshTask = object : Runnable {
            override fun run() {
                if (!isAttached) return
                load(silent = true)
                mainHandler.postDelayed(this, AUTO_REFRESH_MS)
            }
        }
        root.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    isAttached = true
                    mainHandler.removeCallbacks(autoRefreshTask)
                    mainHandler.postDelayed(autoRefreshTask, AUTO_REFRESH_MS)
                }

                override fun onViewDetachedFromWindow(v: View) {
                    isAttached = false
                    mainHandler.removeCallbacks(autoRefreshTask)
                }
            },
        )

        render = {
            holder.removeAllViews()
            val greenFg = LiquidGlass.readableAccent(context, accentGreen)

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
                LiquidGlass.pillButton(context, "刷新", accentGreen, primary = false) { load(silent = false) },
            )
            topCard.addView(titleRow)

            if (routes.isNotEmpty()) {
                val safeRouteIdx = selectedRouteIdx.coerceIn(0, routes.lastIndex)
                selectedRouteIdx = safeRouteIdx
                val activeRoute = routes[safeRouteIdx]
                if (savedMapRouteId != activeRoute.id) {
                    savedMapRouteId = activeRoute.id
                    savedMapScale = 1f
                    savedMapPanX = 0f
                    savedMapPanY = 0f
                }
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

                // 2. 预计到站卡片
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
                            "${routeBuses.size} 辆在线 · 每 15 秒自动刷新$upd",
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

                // 3. 简洁原生交互校巴地图（真实等比地理瓦片底图 + 矢量线路 + 实时车辆，无嵌入式网页）
                val mapFrame = FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        LiquidGlass.dp(context, if (mapExpanded) 460 else 290),
                    ).apply { bottomMargin = LiquidGlass.dp(context, 6) }
                    background = GradientDrawable().apply {
                        cornerRadius = LiquidGlass.dpF(context, 18f)
                        setColor(if (LiquidGlass.isDark(context)) Color.parseColor("#181E29") else Color.parseColor("#EDF1F5"))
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
                    initialScale = savedMapScale,
                    initialPanX = savedMapPanX,
                    initialPanY = savedMapPanY,
                    onTransformChange = { sc, px, py ->
                        savedMapScale = sc
                        savedMapPanX = px
                        savedMapPanY = py
                    },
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
                    LiquidGlass.badge(context, "＋", accentBlue).apply {
                        setOnClickListener { mapView.zoomBy(1.35f) }
                    },
                )
                ctrlRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 5), 1) })
                ctrlRow.addView(
                    LiquidGlass.badge(context, "－", accentBlue).apply {
                        setOnClickListener { mapView.zoomBy(0.75f) }
                    },
                )
                ctrlRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 5), 1) })
                ctrlRow.addView(
                    LiquidGlass.badge(context, "复位", accentTeal).apply {
                        setOnClickListener { mapView.resetTransform() }
                    },
                )
                ctrlRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 5), 1) })
                ctrlRow.addView(
                    LiquidGlass.badge(context, if (mapExpanded) "收起" else "放大", accentGreen).apply {
                        setOnClickListener {
                            mapExpanded = !mapExpanded
                            render()
                        }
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
                holder.addView(LiquidGlass.spacer(context, 4))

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
                            setOnClickListener {
                                selectedStationName = nearStation.name
                                host?.putString(KEY_BUS_STATION, selectedStationName)
                                render()
                            }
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
        }

        render()
        load(silent = false)
        root.addView(holder)
        return root
    }

    /**
     * 简洁原生校巴地图视图：
     * - 采用标准 Web Mercator 等比地理投影（无横向/纵向拉伸变形）
     * - 异步加载极简低饱和度真实校园底图瓦片（GCJ-02 坐标系与华农校巴坐标精确对齐，离线自动退回极简网格）
     * - 叠加高对比度蓝色线路、白色描边站点、橙色候车站与实时车辆航向胶囊
     */
    private inner class BusRouteMapView(
        context: Context,
        private val route: BusRoute,
        private val selectedStationIdx: Int,
        private val buses: List<LiveBus>,
        private val dark: Boolean,
        initialScale: Float,
        initialPanX: Float,
        initialPanY: Float,
        private val onTransformChange: (Float, Float, Float) -> Unit,
        private val onSelectStation: (Int) -> Unit,
    ) : View(context) {

        private var scaleFactor = initialScale.coerceIn(0.75f, 3.8f)
        private var panX = initialPanX
        private var panY = initialPanY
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
                    val prev = scaleFactor
                    val next = (scaleFactor * detector.scaleFactor).coerceIn(0.75f, 3.8f)
                    if (next != prev) {
                        val ratio = next / prev
                        val fx = detector.focusX - width / 2f
                        val fy = detector.focusY - height / 2f
                        panX = (panX - fx) * ratio + fx
                        panY = (panY - fy) * ratio + fy
                        scaleFactor = next
                        onTransformChange(scaleFactor, panX, panY)
                        invalidate()
                    }
                    return true
                }
            },
        )

        private val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = if (dark) {
                // 暗色模式：反转并低饱和偏冷灰蓝，保持简洁不抢眼
                val invert = ColorMatrix(
                    floatArrayOf(
                        -0.78f, 0f, 0f, 0f, 215f,
                        0f, -0.78f, 0f, 0f, 222f,
                        0f, 0f, -0.72f, 0f, 232f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                )
                val sat = ColorMatrix().apply { setSaturation(0.22f) }
                invert.postConcat(sat)
                ColorMatrixColorFilter(invert)
            } else {
                // 亮色模式：柔和低饱和极简底图，突出线路与校巴胶囊
                val sat = ColorMatrix().apply { setSaturation(0.30f) }
                val soft = ColorMatrix(
                    floatArrayOf(
                        0.92f, 0f, 0f, 0f, 16f,
                        0f, 0.93f, 0f, 0f, 16f,
                        0f, 0f, 0.91f, 0f, 16f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                )
                sat.postConcat(soft)
                ColorMatrixColorFilter(sat)
            }
        }
        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#242E3F") else Color.parseColor("#D8E0E8")
            strokeWidth = LiquidGlass.dpF(context, 1f)
        }
        private val routeCasingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#CC0F172A") else Color.parseColor("#EEFFFFFF")
            style = Paint.Style.STROKE
            strokeWidth = LiquidGlass.dpF(context, 6.2f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2563EB")
            style = Paint.Style.STROKE
            strokeWidth = LiquidGlass.dpF(context, 3.4f)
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
        private val selectedHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38EA580C")
            style = Paint.Style.FILL
        }
        private val selectedFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EA580C")
            style = Paint.Style.FILL
        }
        private val selectedRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = LiquidGlass.dpF(context, 2.8f)
        }
        private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#CC0F172A") else Color.parseColor("#D9FFFFFF")
            style = Paint.Style.FILL
        }
        private val selectedLabelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EA580C")
            style = Paint.Style.FILL
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#F1F5F9") else Color.parseColor("#0F172A")
            textSize = LiquidGlass.dpF(context, 10f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        private val selectedLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = LiquidGlass.dpF(context, 10.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        private val busBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#14532D")
            style = Paint.Style.FILL
        }
        private val busDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#22C55E")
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
        private val hudBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#B80F172A") else Color.parseColor("#CCFFFFFF")
            style = Paint.Style.FILL
        }
        private val hudLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#CBD5E1") else Color.parseColor("#334155")
            style = Paint.Style.STROKE
            strokeWidth = LiquidGlass.dpF(context, 1.4f)
        }
        private val hudTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#CBD5E1") else Color.parseColor("#334155")
            textSize = LiquidGlass.dpF(context, 9.5f)
            textAlign = Paint.Align.CENTER
        }

        fun resetTransform() {
            scaleFactor = 1f
            panX = 0f
            panY = 0f
            onTransformChange(scaleFactor, panX, panY)
            invalidate()
        }

        fun zoomBy(multiplier: Float) {
            val prev = scaleFactor
            val next = (scaleFactor * multiplier).coerceIn(0.75f, 3.8f)
            if (next != prev) {
                val ratio = next / prev
                panX *= ratio
                panY *= ratio
                scaleFactor = next
                onTransformChange(scaleFactor, panX, panY)
                invalidate()
            }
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
                        onTransformChange(scaleFactor, panX, panY)
                        invalidate()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved && !scaleDetector.isInProgress) {
                        val hitRadius = LiquidGlass.dpF(context, 26f)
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

        private fun lngToWorldX(lng: Double, z: Int): Double {
            val scale = 256.0 * (1 shl z)
            return (lng + 180.0) / 360.0 * scale
        }

        private fun latToWorldY(lat: Double, z: Int): Double {
            val scale = 256.0 * (1 shl z)
            val rad = Math.toRadians(lat.coerceIn(-85.0, 85.0))
            return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * scale
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            // 1. 兜底极简坐标网格（底图瓦片加载前立即可见）
            val step = LiquidGlass.dpF(context, 44f)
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

            // 2. 等比 Web Mercator 投影（根据当前视图与缩放自动挑选清晰瓦片层级 z=14..16）
            val tileZoom = when {
                scaleFactor >= 1.65f -> 16
                scaleFactor < 0.82f -> 14
                else -> 15
            }
            val xs = allLngs.map { lngToWorldX(it, tileZoom) }
            val ys = allLats.map { latToWorldY(it, tileZoom) }
            val minWx = xs.minOrNull() ?: return
            val maxWx = xs.maxOrNull() ?: return
            val minWy = ys.minOrNull() ?: return
            val maxWy = ys.maxOrNull() ?: return
            val centerWx = (minWx + maxWx) / 2.0
            val centerWy = (minWy + maxWy) / 2.0
            val spanWx = (maxWx - minWx).coerceAtLeast(180.0)
            val spanWy = (maxWy - minWy).coerceAtLeast(120.0)

            val padX = LiquidGlass.dpF(context, 42f)
            val padY = LiquidGlass.dpF(context, 48f)
            val usableW = (w - padX * 2f).coerceAtLeast(60f)
            val usableH = (h - padY * 2f).coerceAtLeast(60f)
            // 统一纵横比缩放，彻底避免地图拉伸变形
            val baseFitScale = min(usableW / spanWx.toFloat(), usableH / spanWy.toFloat())
            val effectiveScale = baseFitScale * scaleFactor

            fun worldToScreen(wx: Double, wy: Double): Pair<Float, Float> {
                val sx = ((wx - centerWx) * effectiveScale).toFloat() + w / 2f + panX
                val sy = ((wy - centerWy) * effectiveScale).toFloat() + h / 2f + panY
                return sx to sy
            }

            fun screenToWorld(sx: Float, sy: Float): Pair<Double, Double> {
                val wx = centerWx + (sx - w / 2f - panX) / effectiveScale
                val wy = centerWy + (sy - h / 2f - panY) / effectiveScale
                return wx to wy
            }

            // 3. 渲染覆盖视口的极简地理底图瓦片
            val (topLeftWx, topLeftWy) = screenToWorld(0f, 0f)
            val (botRightWx, botRightWy) = screenToWorld(w, h)
            val maxTileIdx = (1 shl tileZoom) - 1
            val startTx = floor(topLeftWx / 256.0).toInt().coerceIn(0, maxTileIdx)
            val endTx = floor(botRightWx / 256.0).toInt().coerceIn(0, maxTileIdx)
            val startTy = floor(topLeftWy / 256.0).toInt().coerceIn(0, maxTileIdx)
            val endTy = floor(botRightWy / 256.0).toInt().coerceIn(0, maxTileIdx)
            val tileDst = RectF()
            val tileSrc = Rect()
            for (tx in startTx..endTx) {
                for (ty in startTy..endTy) {
                    val bmp = getOrFetchTile(tileZoom, tx, ty) { postInvalidate() }
                    if (bmp != null && !bmp.isRecycled) {
                        val (left, top) = worldToScreen(tx * 256.0, ty * 256.0)
                        val (right, bottom) = worldToScreen((tx + 1) * 256.0, (ty + 1) * 256.0)
                        // 多延展 0.5px 避免瓦片接缝白线
                        tileDst.set(left - 0.5f, top - 0.5f, right + 0.5f, bottom + 0.5f)
                        tileSrc.set(0, 0, bmp.width, bmp.height)
                        canvas.drawBitmap(bmp, tileSrc, tileDst, tilePaint)
                    }
                }
            }

            // 4. 线路折线（外描边 + 亮蓝主线）
            projectedStations.clear()
            val path = Path()
            route.stations.forEachIndexed { idx, s ->
                val (sx, sy) = worldToScreen(lngToWorldX(s.lng, tileZoom), latToWorldY(s.lat, tileZoom))
                projectedStations += sx to sy
                if (idx == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
            }
            canvas.drawPath(path, routeCasingPaint)
            canvas.drawPath(path, linePaint)

            // 5. 站点圆点与防重叠胶囊站名
            val rNormal = LiquidGlass.dpF(context, 5.2f)
            val rSel = LiquidGlass.dpF(context, 8.8f)
            val placedLabels = mutableListOf<Pair<Float, Float>>()

            // 先绘制普通站点，最后绘制候车站以确保高亮始终在最上层
            route.stations.forEachIndexed { idx, s ->
                if (idx == selectedStationIdx) return@forEachIndexed
                val (sx, sy) = projectedStations[idx]
                canvas.drawCircle(sx, sy, rNormal, stationFill)
                canvas.drawCircle(sx, sy, rNormal, stationStroke)
                val shortLabel = s.name.substringBefore("（").substringBefore("(")
                val minGap = if (scaleFactor >= 1.5f) LiquidGlass.dpF(context, 42f) else LiquidGlass.dpF(context, 56f)
                val tooClose = placedLabels.any { (px, py) ->
                    hypot((sx - px).toDouble(), (sy - py).toDouble()) < minGap
                }
                val selectedPos = projectedStations.getOrNull(selectedStationIdx)
                val nearSelected = selectedPos != null &&
                    hypot((sx - selectedPos.first).toDouble(), (sy - selectedPos.second).toDouble()) < LiquidGlass.dpF(context, 48f)
                if (!tooClose && !nearSelected && (idx == 0 || idx == route.stations.lastIndex || idx % 2 == 0 || scaleFactor >= 1.6f)) {
                    drawLabelPill(canvas, shortLabel, sx, sy + rNormal + LiquidGlass.dpF(context, 13f), selected = false)
                    placedLabels += sx to sy
                }
            }

            if (selectedStationIdx in route.stations.indices) {
                val (sx, sy) = projectedStations[selectedStationIdx]
                val s = route.stations[selectedStationIdx]
                canvas.drawCircle(sx, sy, rSel + LiquidGlass.dpF(context, 6f), selectedHalo)
                canvas.drawCircle(sx, sy, rSel, selectedFill)
                canvas.drawCircle(sx, sy, rSel, selectedRing)
                val selLabel = s.name.substringBefore("（").substringBefore("(")
                drawLabelPill(canvas, selLabel, sx, sy - rSel - LiquidGlass.dpF(context, 10f), selected = true)
            }

            // 6. 在线车辆实时定位胶囊 + 航向箭头
            buses.forEach { bus ->
                val (bx, by) = worldToScreen(lngToWorldX(bus.lng, tileZoom), latToWorldY(bus.lat, tileZoom))
                // 定位圆点与航向小三角
                canvas.drawCircle(bx, by, LiquidGlass.dpF(context, 5.5f), busBorderPaint)
                canvas.drawCircle(bx, by, LiquidGlass.dpF(context, 4.5f), busDotPaint)
                if (bus.speedKmh >= 3.0 && bus.headingDeg >= 0.0) {
                    canvas.save()
                    canvas.rotate(bus.headingDeg.toFloat(), bx, by)
                    val arrow = Path().apply {
                        val tip = LiquidGlass.dpF(context, 12f)
                        val base = LiquidGlass.dpF(context, 6f)
                        val halfW = LiquidGlass.dpF(context, 4f)
                        moveTo(bx, by - tip)
                        lineTo(bx - halfW, by - base)
                        lineTo(bx + halfW, by - base)
                        close()
                    }
                    canvas.drawPath(arrow, busBgPaint)
                    canvas.restore()
                }
                val tag = "校巴 ${bus.shortNo}"
                val tw = busTextPaint.measureText(tag) + LiquidGlass.dpF(context, 16f)
                val th = LiquidGlass.dpF(context, 22f)
                val lift = LiquidGlass.dpF(context, 10f)
                val rect = RectF(bx - tw / 2f, by - lift - th, bx + tw / 2f, by - lift)
                val rad = th / 2f
                canvas.drawRoundRect(rect, rad, rad, busBgPaint)
                canvas.drawRoundRect(rect, rad, rad, busBorderPaint)
                val fm = busTextPaint.fontMetrics
                val textY = rect.centerY() - (fm.ascent + fm.descent) / 2f
                canvas.drawText(tag, rect.centerX(), textY, busTextPaint)
            }

            // 7. 左下角动态比例尺 + 右下角简洁标识
            val avgLat = allLats.average()
            val metersPerWorldPx = (156543.03392 * cos(Math.toRadians(avgLat))) / (1 shl tileZoom)
            val metersPerScreenPx = metersPerWorldPx / effectiveScale
            val targetBarPx = LiquidGlass.dpF(context, 56f)
            val rawMeters = metersPerScreenPx * targetBarPx
            val niceMeters = when {
                rawMeters < 75 -> 50
                rawMeters < 150 -> 100
                rawMeters < 350 -> 200
                rawMeters < 750 -> 500
                else -> 1000
            }
            val barPx = (niceMeters / metersPerScreenPx).toFloat().coerceIn(LiquidGlass.dpF(context, 28f), LiquidGlass.dpF(context, 92f))
            val margin = LiquidGlass.dpF(context, 10f)
            val barLeft = margin + LiquidGlass.dpF(context, 6f)
            val barBottom = h - margin - LiquidGlass.dpF(context, 5f)
            val scaleBg = RectF(
                margin,
                barBottom - LiquidGlass.dpF(context, 18f),
                barLeft + barPx + LiquidGlass.dpF(context, 6f),
                h - margin,
            )
            canvas.drawRoundRect(scaleBg, LiquidGlass.dpF(context, 8f), LiquidGlass.dpF(context, 8f), hudBgPaint)
            canvas.drawLine(barLeft, barBottom, barLeft + barPx, barBottom, hudLinePaint)
            canvas.drawLine(barLeft, barBottom - LiquidGlass.dpF(context, 4f), barLeft, barBottom, hudLinePaint)
            canvas.drawLine(barLeft + barPx, barBottom - LiquidGlass.dpF(context, 4f), barLeft + barPx, barBottom, hudLinePaint)
            val scaleText = if (niceMeters >= 1000) "${niceMeters / 1000} km" else "$niceMeters m"
            canvas.drawText(scaleText, barLeft + barPx / 2f, barBottom - LiquidGlass.dpF(context, 5f), hudTextPaint)

            val attrText = "简洁地图 · 实时定位"
            val attrW = hudTextPaint.measureText(attrText) + LiquidGlass.dpF(context, 12f)
            val attrH = LiquidGlass.dpF(context, 18f)
            val attrRect = RectF(w - margin - attrW, h - margin - attrH, w - margin, h - margin)
            canvas.drawRoundRect(attrRect, LiquidGlass.dpF(context, 8f), LiquidGlass.dpF(context, 8f), hudBgPaint)
            val afm = hudTextPaint.fontMetrics
            canvas.drawText(attrText, attrRect.centerX(), attrRect.centerY() - (afm.ascent + afm.descent) / 2f, hudTextPaint)
        }

        private fun drawLabelPill(canvas: Canvas, text: String, cx: Float, cy: Float, selected: Boolean) {
            val paint = if (selected) selectedLabelPaint else labelPaint
            val bg = if (selected) selectedLabelBgPaint else labelBgPaint
            val padH = LiquidGlass.dpF(context, 6f)
            val padV = LiquidGlass.dpF(context, 3f)
            val tw = paint.measureText(text)
            val fm = paint.fontMetrics
            val th = fm.descent - fm.ascent
            val rect = RectF(
                cx - tw / 2f - padH,
                cy - th / 2f - padV,
                cx + tw / 2f + padH,
                cy + th / 2f + padV,
            )
            val r = LiquidGlass.dpF(context, 7f)
            canvas.drawRoundRect(rect, r, r, bg)
            canvas.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2f, paint)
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
        private const val AUTO_REFRESH_MS = 15_000L

        private val tileCache = LruCache<String, Bitmap>(48)
        private val tileInFlight = Collections.synchronizedSet(mutableSetOf<String>())
        private val tileExecutor = Executors.newFixedThreadPool(3)

        private fun getOrFetchTile(z: Int, x: Int, y: Int, onLoaded: () -> Unit): Bitmap? {
            val key = "$z/$x/$y"
            tileCache.get(key)?.let { if (!it.isRecycled) return it }
            if (!tileInFlight.add(key)) return null
            tileExecutor.execute {
                try {
                    val bmp = downloadTile(z, x, y)
                    if (bmp != null) {
                        tileCache.put(key, bmp)
                        onLoaded()
                    }
                } finally {
                    tileInFlight.remove(key)
                }
            }
            return null
        }

        private fun downloadTile(z: Int, x: Int, y: Int): Bitmap? {
            val hostIdx = ((x + y) and 3) + 1
            val urls = listOf(
                // 高德简洁道路底图（GCJ-02 与华农校巴坐标精确对齐，国内秒开）
                "https://webrd0$hostIdx.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&x=$x&y=$y&z=$z",
                // 兜底 OpenStreetMap 瓦片
                "https://tile.openstreetmap.org/$z/$x/$y.png",
            )
            for (url in urls) {
                val bmp = runCatching {
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5_000
                        readTimeout = 5_000
                        setRequestProperty("User-Agent", "OpeningSchool/Android")
                    }
                    try {
                        if (conn.responseCode in 200..299) {
                            conn.inputStream.use { BitmapFactory.decodeStream(it) }
                        } else {
                            null
                        }
                    } finally {
                        conn.disconnect()
                    }
                }.getOrNull()
                if (bmp != null) return bmp
            }
            return null
        }
    }
}
