package com.openschedule.plugin.hzau.utilities

import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import com.openschedule.plugin.hzau.shared.HzauCasSession
import com.openschedule.plugin.hzau.shared.HzauLionClient
import com.openschedule.plugin.hzau.shared.HzauParsers
import com.openschedule.plugin.hzau.shared.HzauPayments
import com.openschedule.plugin.hzau.shared.LionSession
import com.openschedule.plugin.hzau.shared.LiquidGlass
import com.openschedule.plugin.sdk.HostPlugin
import com.openschedule.plugin.sdk.NativeScreen
import com.openschedule.plugin.sdk.NativeWidget
import com.openschedule.plugin.sdk.PluginHost
import org.json.JSONArray
import org.json.JSONObject

/**
 * 华农「水电网与缴费中心」原生液态玻璃插件。
 * - 自动读取设置里的统一校园账号；
 * - 寝室楼栋/楼层/房间全部改用原生下拉框（Spinner）；
 * - 校园网费结构化展示余额/套餐/到期日/在线终端；
 * - 官方缴费页内嵌官方 WebView，自动携带 CAS Cookie。
 */
class UtilitiesPlugin : HostPlugin {

    private var host: PluginHost? = null
    private val accentOrange = Color.parseColor("#EA580C")
    private val accentBlue = Color.parseColor("#0071E3")
    private val accentGreen = Color.parseColor("#16A34A")
    private val accentRed = Color.parseColor("#FF3B30")

    private val buildings = listOf(
        "博01栋", "博02栋", "博03栋", "博04栋", "博05栋", "博06栋", "博07栋", "博08栋",
        "博09栋", "博10栋", "博11栋", "博12栋A", "博12栋B", "博12栋C", "博13栋", "博14栋", "博15栋",
        "荟01栋", "荟02栋", "荟03栋", "荟04栋", "荟05栋", "荟06栋", "荟07栋", "荟08栋",
        "荟09栋", "荟10栋", "荟11栋", "荟12栋", "荟13栋", "荟14栋", "荟15栋", "荟16栋",
        "荟17栋", "荟18栋", "荟19栋", "荟20栋", "荟21栋A", "荟21栋B",
    )
    private val floors = listOf("1楼", "2楼", "3楼", "4楼", "5楼", "6楼")

    override fun onCreate(host: PluginHost) {
        this.host = host
    }

    override fun onDestroy() {
        host = null
    }

    override fun screens(): List<NativeScreen> = listOf(
        NativeScreen("power", "寝室电费", "bolt") { ctx -> buildDormPowerScreen(ctx) },
        NativeScreen("network", "校园网费", "cloud") { ctx -> buildNetworkScreen(ctx) },
        NativeScreen("payments", "官方缴费", "star") { ctx -> buildPaymentsScreen(ctx) },
    )

    override fun widgets(): List<NativeWidget> = listOf(
        NativeWidget("utilities_overview", "水电网", "bolt", columns = 1, rows = 1) { ctx ->
            buildOverviewWidget(ctx)
        },
    )

    private fun credentials(): Pair<String, String> =
        host?.getString("campus.username", "").orEmpty() to host?.getString("campus.password", "").orEmpty()

    private fun casTgc(): String = host?.getString("campus.cas_tgc", "").orEmpty()

    private fun hasCasAuth(): Boolean {
        val (u, p) = credentials()
        return casTgc().isNotBlank() || (u.isNotBlank() && p.isNotBlank())
    }

    // ---------------------------------------------------------------- 页面 1：寝室电费（下拉框选房）

    private fun buildDormPowerScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        var selectedBuildIdx = buildings.indexOf(host?.getString(KEY_BUILD, "博01栋")).coerceAtLeast(0)
        var selectedFloorIdx = floors.indexOf(host?.getString(KEY_FLOOR, "1楼")).coerceAtLeast(0)
        var roomsJson: JSONArray? = host?.getString(KEY_CACHE_ROOMS, null)?.let { runCatching { JSONArray(it) }.getOrNull() }
        var statusMsg = ""
        var roomStatus = ""

        lateinit var render: () -> Unit

        fun queryPower(code: String) {
            if (code.isBlank()) return
            val (u, p) = credentials()
            if (u.isBlank() || p.isBlank()) {
                LiquidGlass.openSettingsLogin(context, host)
                return
            }
            statusMsg = "正在查询电费余额..."
            render()
            LiquidGlass.runAsync(
                work = {
                    var token = host?.getString("campus.portal_token", "").orEmpty()
                    if (token.isBlank()) {
                        token = HzauLionClient.login(u, p).portalToken
                        host?.putString("campus.portal_token", token)
                    }
                    try {
                        HzauLionClient.getPowerValue(LionSession(u, token), code)
                    } catch (_: Exception) {
                        val refreshed = HzauLionClient.login(u, p)
                        host?.putString("campus.portal_token", refreshed.portalToken)
                        HzauLionClient.getPowerValue(refreshed, code)
                    }
                },
                onSuccess = { obj ->
                    LiquidGlass.safePut(host, KEY_CACHE_POWER, obj.toString())
                    statusMsg = ""
                    render()
                },
                onError = { err ->
                    statusMsg = "查询失败：${err.message}"
                    render()
                },
            )
        }

        fun loadRooms(buildIdx: Int, floorIdx: Int) {
            val b = buildings[buildIdx]
            val f = floors[floorIdx]
            roomStatus = "正在加载 $b $f 房间..."
            render()
            LiquidGlass.runAsync(
                work = { HzauLionClient.getPowerRooms(b, f) },
                onSuccess = { arr ->
                    roomsJson = arr
                    LiquidGlass.safePut(host, KEY_CACHE_ROOMS, arr.toString())
                    roomStatus = "共 ${arr.length()} 间"
                    render()
                },
                onError = { err ->
                    roomStatus = "加载失败：${err.message}"
                    render()
                },
            )
        }

        render = {
            holder.removeAllViews()
            val (u, p) = credentials()
            if (u.isBlank() || p.isBlank()) {
                holder.addView(LiquidGlass.accountMissingCard(context, accentOrange, host))
            }

            val cachedPower = host?.getString(KEY_CACHE_POWER, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
            val boundLabel = host?.getString(KEY_ROOM_LABEL, "").orEmpty()
            val boundCode = host?.getString(KEY_ROOM_CODE, "").orEmpty()
            val balance = cachedPower?.optDouble("value", -1.0) ?: -1.0
            val lastTime = cachedPower?.optString("lastTime").orEmpty()
            val lowPower = balance in 0.0..20.0
            val valColor = LiquidGlass.readableAccent(context, if (lowPower) accentRed else accentOrange)

            val hero = LiquidGlass.card(context, tintColor = if (lowPower) accentRed else accentOrange)
            val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            head.addView(
                LiquidGlass.text(
                    context,
                    if (boundLabel.isNotBlank()) "$boundLabel · 电费余额" else "未绑定寝室",
                    14.5f,
                    valColor,
                    bold = true,
                ),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (balance >= 0) {
                head.addView(
                    LiquidGlass.badge(
                        context,
                        if (lowPower) "余额偏低" else "余额充足",
                        if (lowPower) accentRed else accentGreen,
                    ),
                )
            }
            hero.addView(head)
            hero.addView(LiquidGlass.spacer(context, 4))
            hero.addView(
                LiquidGlass.text(
                    context,
                    if (balance >= 0) "¥${"%.2f".format(balance)}" else "¥--",
                    32f,
                    valColor,
                    bold = true,
                ),
            )
            if (lastTime.isNotBlank()) {
                hero.addView(
                    LiquidGlass.text(context, "更新时间：$lastTime", 12f, LiquidGlass.textSecondary(context)),
                )
            }
            if (statusMsg.isNotBlank()) {
                hero.addView(
                    LiquidGlass.text(context, statusMsg, 12.5f, LiquidGlass.textSecondary(context))
                        .apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) },
                )
            }
            hero.addView(LiquidGlass.spacer(context, 10))
            hero.addView(
                LiquidGlass.pillButton(context, "刷新电费余额", accentOrange) {
                    if (boundCode.isBlank()) {
                        Toast.makeText(context, "请先在下方选择寝室", Toast.LENGTH_SHORT).show()
                    } else {
                        queryPower(boundCode)
                    }
                },
            )
            holder.addView(hero)

            // 下拉框选择楼栋 / 楼层 / 寝室
            val pickerCard = LiquidGlass.card(context)
            pickerCard.addView(LiquidGlass.text(context, "选择寝室", 15f, bold = true))
            pickerCard.addView(LiquidGlass.spacer(context, 8))

            val row1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row1.addView(
                LiquidGlass.dropdown(context, buildings, selectedBuildIdx) { idx ->
                    selectedBuildIdx = idx
                    host?.putString(KEY_BUILD, buildings[idx])
                    loadRooms(selectedBuildIdx, selectedFloorIdx)
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f),
            )
            row1.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 8), 1) })
            row1.addView(
                LiquidGlass.dropdown(context, floors, selectedFloorIdx) { idx ->
                    selectedFloorIdx = idx
                    host?.putString(KEY_FLOOR, floors[idx])
                    loadRooms(selectedBuildIdx, selectedFloorIdx)
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            pickerCard.addView(row1)
            pickerCard.addView(LiquidGlass.spacer(context, 10))

            val arr = roomsJson
            if (arr != null && arr.length() > 0) {
                val names = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("text") }
                val codes = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("value") }
                val currentRoomIdx = codes.indexOf(boundCode).coerceAtLeast(0)
                pickerCard.addView(
                    LiquidGlass.dropdown(context, names, currentRoomIdx) { idx ->
                        host?.putString(KEY_ROOM_CODE, codes[idx])
                        host?.putString(KEY_ROOM_LABEL, names[idx])
                        queryPower(codes[idx])
                    },
                )
            } else {
                pickerCard.addView(
                    LiquidGlass.pillButton(context, "加载房间列表", accentBlue, primary = false) {
                        loadRooms(selectedBuildIdx, selectedFloorIdx)
                    },
                )
            }
            if (roomStatus.isNotBlank()) {
                pickerCard.addView(
                    LiquidGlass.text(context, roomStatus, 12f, LiquidGlass.textSecondary(context))
                        .apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) },
                )
            }
            holder.addView(pickerCard)
        }

        render()
        if (roomsJson == null) loadRooms(selectedBuildIdx, selectedFloorIdx)
        root.addView(holder)
        return root
    }

    // ---------------------------------------------------------------- 页面 2：校园网费（结构化余额 + 在线终端）

    private fun buildNetworkScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var statusMsg = ""
        var autoTriggered = false

        lateinit var render: () -> Unit

        fun syncNetwork() {
            val (u, p) = credentials()
            val tgc = casTgc()
            if (tgc.isBlank() && (u.isBlank() || p.isBlank())) {
                LiquidGlass.openSettingsLogin(context, host)
                return
            }
            statusMsg = "正在查询校园网账户..."
            render()
            LiquidGlass.runAsync(
                work = {
                    val cas = HzauCasSession()
                    cas.loginOrRestore(u, p, tgc)
                    val tables = cas.fetchNetworkTables()
                    val outer = JSONArray()
                    tables.forEach { tbl ->
                        val tblArr = JSONArray()
                        tbl.forEach { row ->
                            val r = JSONArray()
                            row.forEach { r.put(it) }
                            tblArr.put(r)
                        }
                        outer.put(tblArr)
                    }
                    LiquidGlass.safePut(host, KEY_CACHE_NETWORK, outer.toString())
                    val parsed = HzauParsers.parseNetworkOverview(tables)
                    if (parsed.balance.isNotBlank()) {
                        host?.putString(KEY_CACHE_NET_BALANCE, parsed.balance)
                    }
                },
                onSuccess = {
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
            val (u, p) = credentials()
            if (u.isBlank() || p.isBlank()) {
                holder.addView(LiquidGlass.accountMissingCard(context, accentBlue, host))
            }

            val tables = readNetworkTables()
            val ov = HzauParsers.parseNetworkOverview(tables)
            val blueFg = LiquidGlass.readableAccent(context, accentBlue)

            val hero = LiquidGlass.card(context, tintColor = accentBlue)
            val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            head.addView(
                LiquidGlass.text(context, ov.productName.ifBlank { "校园网账户" }, 14.5f, blueFg, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (ov.settleDate.isNotBlank()) {
                head.addView(LiquidGlass.badge(context, "到期 ${ov.settleDate}", accentGreen))
            }
            hero.addView(head)
            hero.addView(LiquidGlass.spacer(context, 4))
            hero.addView(
                LiquidGlass.text(
                    context,
                    if (ov.balance.isNotBlank()) "¥ ${ov.balance}" else "¥ --",
                    32f,
                    blueFg,
                    bold = true,
                ),
            )
            if (ov.usedTraffic.isNotBlank() || ov.usedDuration.isNotBlank()) {
                hero.addView(LiquidGlass.spacer(context, 10))
                hero.addView(
                    LiquidGlass.metricGrid(
                        context,
                        listOf(
                            Triple("已用流量", ov.usedTraffic.ifBlank { "--" }, accentBlue),
                            Triple("已用时长", ov.usedDuration.ifBlank { "--" }, accentGreen),
                            Triple("在线设备", "${ov.devices.size} 台", accentOrange),
                        ),
                    ),
                )
            }
            if (statusMsg.isNotBlank()) {
                hero.addView(
                    LiquidGlass.text(context, statusMsg, 12.5f, LiquidGlass.textSecondary(context))
                        .apply { setPadding(0, LiquidGlass.dp(context, 8), 0, 0) },
                )
            }
            hero.addView(LiquidGlass.spacer(context, 10))
            hero.addView(LiquidGlass.pillButton(context, "刷新校园网概况", accentBlue) { syncNetwork() })
            holder.addView(hero)

            if (ov.devices.isNotEmpty()) {
                holder.addView(LiquidGlass.sectionTitle(context, "在线终端"))
                val devCard = LiquidGlass.card(context)
                ov.devices.forEachIndexed { idx, d ->
                    if (idx > 0) devCard.addView(LiquidGlass.divider(context))
                    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    val left = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    left.addView(LiquidGlass.text(context, d.ip, 14.5f, bold = true))
                    left.addView(LiquidGlass.text(context, "上线：${d.onlineTime}", 12f, LiquidGlass.textSecondary(context)))
                    row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    row.addView(LiquidGlass.badge(context, "在线", accentGreen))
                    devCard.addView(row)
                }
                holder.addView(devCard)
            }
        }

        render()
        if (readNetworkTables().isEmpty() && credentials().first.isNotBlank() && !autoTriggered) {
            autoTriggered = true
            syncNetwork()
        }
        root.addView(holder)
        return root
    }

    // ---------------------------------------------------------------- 页面 3：应用内接入官方缴费入口

    private fun buildPaymentsScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val channels = listOf("网费充值", "电费充值", "学费缴费")
        val urls = listOf(
            "https://zizhu.hzau.edu.cn/pays",
            "https://sdgl.hzau.edu.cn/mobile/",
            "http://jccpay.hzau.edu.cn/",
        )
        var selectedIdx = 0
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        fun loadChannel(idx: Int) {
            holder.removeAllViews()
            val top = LiquidGlass.card(context, padV = 10, bottomMarginDp = 10)
            top.addView(
                LiquidGlass.chipRow(context, channels, idx, accentBlue) { next ->
                    selectedIdx = next
                    loadChannel(next)
                },
            )
            val status = LiquidGlass.text(context, "正在接入官方缴费页面...", 12.5f, LiquidGlass.textSecondary(context))
            top.addView(status)
            holder.addView(top)

            val webBox = LiquidGlass.card(context, padH = 6, padV = 6, bottomMarginDp = 10)
            holder.addView(webBox)

            val fallbackBtn = LiquidGlass.pillButton(context, "在浏览器 / 外部打开官方页", accentOrange, primary = false) {
                val url = if (idx == 1) HzauPayments.buildWeComDormPowerUrl() else urls[idx]
                LiquidGlass.openUrl(context, url)
            }
            holder.addView(fallbackBtn)

            val (u, p) = credentials()
            val tgc = casTgc()
            if (idx == 0 && (tgc.isNotBlank() || (u.isNotBlank() && p.isNotBlank()))) {
                // 网费：后台 CAS 登录 zizhu.hzau.edu.cn 并把已授权 Cookie 注入应用内 WebView
                LiquidGlass.runAsync(
                    work = {
                        val cas = HzauCasSession()
                        cas.loginOrRestore(u, p, tgc)
                        cas.request("GET", "https://zizhu.hzau.edu.cn/sso/ids")
                        cas.cookiesForUrl("https://zizhu.hzau.edu.cn/pays")
                    },
                    onSuccess = { cookies ->
                        status.text = "已授权校园网官方缴费页"
                        webBox.removeAllViews()
                        webBox.addView(
                            LiquidGlass.embeddedWebView(
                                context,
                                urls[0],
                                mapOf("https://zizhu.hzau.edu.cn" to cookies),
                            ),
                        )
                    },
                    onError = {
                        status.text = "官方缴费页"
                        webBox.removeAllViews()
                        webBox.addView(LiquidGlass.embeddedWebView(context, urls[0]))
                    },
                )
            } else {
                status.text = channels[idx]
                webBox.addView(LiquidGlass.embeddedWebView(context, urls[idx]))
            }
        }

        loadChannel(selectedIdx)
        root.addView(holder)
        return root
    }

    private fun readNetworkTables(): List<List<List<String>>> {
        val raw = host?.getString(KEY_CACHE_NETWORK, null) ?: return emptyList()
        val outer = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val tables = mutableListOf<List<List<String>>>()
        for (t in 0 until outer.length()) {
            val tblArr = outer.optJSONArray(t) ?: continue
            val rows = mutableListOf<List<String>>()
            for (r in 0 until tblArr.length()) {
                val rowArr = tblArr.optJSONArray(r) ?: continue
                rows += (0 until rowArr.length()).map { rowArr.optString(it) }
            }
            tables += rows
        }
        return tables
    }

    // ---------------------------------------------------------------- 主页直观组件

    private fun buildOverviewWidget(context: Context): View {
        val cachedPower = host?.getString(KEY_CACHE_POWER, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        val balance = cachedPower?.optDouble("value", -1.0) ?: -1.0
        val netBal = host?.getString(KEY_CACHE_NET_BALANCE, "").orEmpty()
        val room = host?.getString(KEY_ROOM_LABEL, "").orEmpty().ifBlank { "电费余额" }
        val low = balance in 0.0..20.0
        val fg = LiquidGlass.readableAccent(context, if (low) accentRed else accentOrange)
        return LiquidGlass.unifiedWidget(
            context = context,
            title = room,
            value = if (balance >= 0) "¥${"%.2f".format(balance)}" else "未绑定",
            subtitle = if (netBal.isNotBlank()) "网费 ¥$netBal" else "电费余额",
            accentColor = accentOrange,
            valueColor = fg,
        )
    }

    companion object {
        private const val KEY_BUILD = "build_name"
        private const val KEY_FLOOR = "floor_name"
        private const val KEY_ROOM_CODE = "room_code"
        private const val KEY_ROOM_LABEL = "room_label"
        private const val KEY_CACHE_ROOMS = "cache_rooms"
        private const val KEY_CACHE_POWER = "cache_power"
        private const val KEY_CACHE_NETWORK = "cache_network"
        private const val KEY_CACHE_NET_BALANCE = "cache_net_balance"
    }
}
