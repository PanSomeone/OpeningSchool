package com.openschedule.plugin.hzau.venues

import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import com.openschedule.plugin.hzau.shared.HzauPublicClient
import com.openschedule.plugin.hzau.shared.LiquidGlass
import com.openschedule.plugin.sdk.HostPlugin
import com.openschedule.plugin.sdk.NativeScreen
import com.openschedule.plugin.sdk.NativeWidget
import com.openschedule.plugin.sdk.PluginHost
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 华农「智慧场馆预约」100% 原生亚克力插件（zhcg.hzau.edu.cn）。
 * 自动复用设置中的统一校园账号 CAS 免登换取 /site/cas/token，原生展示各体育场馆实时场地余量、开放时间、收费说明与个人预约取消。
 */
class VenuesPlugin : HostPlugin {

    private var host: PluginHost? = null
    private val accentCyan = Color.parseColor("#0284C7")
    private val accentGreen = Color.parseColor("#16A34A")
    private val accentAmber = Color.parseColor("#D97706")
    private val accentRed = Color.parseColor("#DC2626")

    override fun onCreate(host: PluginHost) {
        this.host = host
    }

    override fun onDestroy() {
        host = null
    }

    override fun screens(): List<NativeScreen> = listOf(
        NativeScreen("venues", "场地查询", "star") { ctx -> buildVenuesScreen(ctx) },
        NativeScreen("my_reserves", "我的预约", "history") { ctx -> buildReservesScreen(ctx) },
    )

    override fun widgets(): List<NativeWidget> = listOf(
        NativeWidget("venues_quick", "智慧场馆", "star", columns = 1, rows = 1) { ctx ->
            buildWidget(ctx)
        },
    )

    private fun credentials(): Pair<String, String> =
        host?.getString("campus.username", "").orEmpty() to host?.getString("campus.password", "").orEmpty()

    private fun ensureVenueToken(forceRelogin: Boolean = false): String {
        val (u, p) = credentials()
        if (u.isBlank() || p.isBlank()) error("请先在「设置」登录华农统一账号")
        val cached = if (!forceRelogin) host?.getString(KEY_VENUE_TOKEN, "").orEmpty() else ""
        if (cached.isNotBlank()) return cached
        val data = HzauPublicClient.loginVenueWithCas(u, p)
        val token = data.optString("token").trim()
        if (token.isBlank()) error("未能获取智慧场馆令牌")
        host?.putString(KEY_VENUE_TOKEN, token)
        return token
    }

    private fun <T> withVenueToken(block: (String) -> T): T {
        val first = ensureVenueToken(forceRelogin = false)
        return try {
            block(first)
        } catch (_: Exception) {
            val fresh = ensureVenueToken(forceRelogin = true)
            block(fresh)
        }
    }

    // ---------------------------------------------------------------- 页面 1：原生场地实时状态

    private fun buildVenuesScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val cyanFg = LiquidGlass.readableAccent(context, accentCyan)

        val today = LocalDate.now()
        val dates = (0L..3L).map { offset ->
            val d = today.plusDays(offset)
            val label = when (offset) {
                0L -> "今天"
                1L -> "明天"
                2L -> "后天"
                else -> d.format(DateTimeFormatter.ofPattern("M/d"))
            }
            d.format(DateTimeFormatter.ISO_LOCAL_DATE) to label
        }

        var scenes = emptyList<Pair<String, String>>() // uuid to sceneName
        var selectedSceneIdx = 0
        var selectedDateIdx = 0
        var courts = JSONArray()
        var statusMsg = ""

        lateinit var render: () -> Unit

        fun loadCourts(sceneIdx: Int, dateIdx: Int) {
            if (scenes.isEmpty()) return
            val (sceneUuid, _) = scenes[sceneIdx.coerceIn(0, scenes.lastIndex)]
            val reserveDate = dates[dateIdx.coerceIn(0, dates.lastIndex)].first
            statusMsg = "正在查询实时场地..."
            render()
            LiquidGlass.runAsync(
                work = {
                    withVenueToken { tok ->
                        HzauPublicClient.getVenueCurrentPage(tok, sceneUuid, reserveDate)
                    }
                },
                onSuccess = { arr ->
                    courts = arr
                    host?.putString(KEY_LAST_COURTS_COUNT, arr.length().toString())
                    statusMsg = ""
                    render()
                },
                onError = { err ->
                    statusMsg = "查询失败：${err.message}"
                    render()
                },
            )
        }

        fun bootstrapScenes() {
            val (u, p) = credentials()
            if (u.isBlank() || p.isBlank()) {
                statusMsg = "请先在「设置」登录华农账号，再同步场馆状态。"
                render()
                return
            }
            statusMsg = "正在连接智慧场馆..."
            render()
            LiquidGlass.runAsync(
                work = {
                    val arr = withVenueToken { tok -> HzauPublicClient.getVenueScenes(tok) }
                    val list = (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        val uuid = o.optString("uuid").trim()
                        val name = o.optString("sceneName").trim()
                        if (uuid.isNotBlank() && name.isNotBlank()) uuid to name else null
                    }
                    val firstCourts = if (list.isNotEmpty()) {
                        withVenueToken { tok ->
                            HzauPublicClient.getVenueCurrentPage(tok, list[0].first, dates[selectedDateIdx].first)
                        }
                    } else {
                        JSONArray()
                    }
                    list to firstCourts
                },
                onSuccess = { (list, arr) ->
                    scenes = list
                    selectedSceneIdx = 0
                    courts = arr
                    host?.putString(KEY_LAST_SCENE_COUNT, list.size.toString())
                    host?.putString(KEY_LAST_COURTS_COUNT, arr.length().toString())
                    statusMsg = ""
                    render()
                },
                onError = { err ->
                    statusMsg = "连接失败：${err.message}"
                    render()
                },
            )
        }

        render = {
            holder.removeAllViews()
            val (u, p) = credentials()
            if (u.isBlank() || p.isBlank()) {
                holder.addView(LiquidGlass.accountMissingCard(context, accentCyan, host))
            }

            val hero = LiquidGlass.card(context, tintColor = accentCyan)
            val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            head.addView(
                LiquidGlass.text(context, "华农智慧场馆", 15.5f, cyanFg, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            head.addView(
                LiquidGlass.pillButton(context, "去下单支付", accentCyan, primary = false) {
                    LiquidGlass.openUrl(context, "https://zhcg.hzau.edu.cn/#/home")
                },
            )
            hero.addView(head)

            if (scenes.isNotEmpty()) {
                hero.addView(LiquidGlass.spacer(context, 8))
                hero.addView(
                    LiquidGlass.chipRow(context, scenes.map { it.second }, selectedSceneIdx, accentCyan) { idx ->
                        selectedSceneIdx = idx
                        loadCourts(idx, selectedDateIdx)
                    },
                )
            }
            hero.addView(LiquidGlass.spacer(context, 6))
            hero.addView(
                LiquidGlass.chipRow(context, dates.map { it.second }, selectedDateIdx, accentGreen) { idx ->
                    selectedDateIdx = idx
                    loadCourts(selectedSceneIdx, idx)
                },
            )
            if (statusMsg.isNotBlank()) {
                hero.addView(
                    LiquidGlass.text(context, statusMsg, 12.5f, LiquidGlass.textSecondary(context))
                        .apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) },
                )
            }
            hero.addView(LiquidGlass.spacer(context, 8))
            hero.addView(
                LiquidGlass.pillButton(context, "刷新场地", accentCyan) {
                    if (scenes.isEmpty()) bootstrapScenes() else loadCourts(selectedSceneIdx, selectedDateIdx)
                },
            )
            holder.addView(hero)

            if (courts.length() > 0) {
                val sceneName = scenes.getOrNull(selectedSceneIdx)?.second.orEmpty()
                holder.addView(LiquidGlass.sectionTitle(context, "$sceneName · 共 ${courts.length()} 块场地"))
                for (i in 0 until courts.length()) {
                    val c = courts.optJSONObject(i) ?: continue
                    val name = c.optString("siteName").ifBlank { "场地 #${i + 1}" }
                    val openState = c.optInt("openState", 0)
                    val resvStatus = c.optString("reserveStatus").trim()
                    val locObj = c.optJSONObject("siteLocation")
                    val locText = listOf(
                        locObj?.optString("buildingName").orEmpty(),
                        locObj?.optString("floorName").orEmpty(),
                        locObj?.optString("roomName").orEmpty(),
                    ).filter { it.isNotBlank() }.joinToString(" · ")
                    val openRule = c.optJSONObject("openRule")
                    val openTime = openRule?.optString("fullOpenTime").orEmpty()
                    val kindName = c.optString("kindName").trim()
                    val feeObj = c.optJSONObject("feeRuleVo")
                    val feeDesc = feeObj?.optString("ruleDesc").orEmpty()

                    val (badgeText, badgeColor) = when {
                        openState != 1 -> "未开放" to accentRed
                        resvStatus.contains("满") || resvStatus.contains("不可") -> resvStatus to accentAmber
                        else -> "开放可查" to accentGreen
                    }

                    val card = LiquidGlass.card(context, padV = 12, bottomMarginDp = 8)
                    val topRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    topRow.addView(
                        LiquidGlass.text(context, name, 15f, bold = true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    topRow.addView(LiquidGlass.badge(context, badgeText, badgeColor))
                    card.addView(topRow)

                    val metaLines = listOfNotNull(
                        locText.takeIf { it.isNotBlank() },
                        if (openTime.isNotBlank()) "开放时段：$openTime" else null,
                        listOf(kindName, feeDesc).filter { it.isNotBlank() }.joinToString(" · ").takeIf { it.isNotBlank() },
                    )
                    metaLines.forEach { line ->
                        card.addView(
                            LiquidGlass.text(context, line, 12.5f, LiquidGlass.textSecondary(context))
                                .apply { setPadding(0, LiquidGlass.dp(context, 3), 0, 0) },
                        )
                    }
                    holder.addView(card)
                }
            }
        }

        render()
        bootstrapScenes()
        root.addView(holder)
        return root
    }

    // ---------------------------------------------------------------- 页面 2：我的预约与取消

    private fun buildReservesScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val cyanFg = LiquidGlass.readableAccent(context, accentCyan)
        var records = JSONArray()
        var history = JSONArray()
        var statusMsg = ""

        lateinit var render: () -> Unit

        fun load() {
            val (u, p) = credentials()
            if (u.isBlank() || p.isBlank()) {
                statusMsg = "请先在「设置」登录华农账号"
                render()
                return
            }
            statusMsg = "正在加载我的预约..."
            render()
            LiquidGlass.runAsync(
                work = {
                    withVenueToken { tok ->
                        HzauPublicClient.getVenueRecords(tok) to HzauPublicClient.getVenueHistory(tok)
                    }
                },
                onSuccess = { (r, h) ->
                    records = r
                    history = h
                    host?.putString(KEY_ACTIVE_RESERVES, r.length().toString())
                    statusMsg = ""
                    render()
                },
                onError = { err ->
                    statusMsg = "加载失败：${err.message}"
                    render()
                },
            )
        }

        fun cancelItem(uuid: String) {
            LiquidGlass.runAsync(
                work = {
                    withVenueToken { tok -> HzauPublicClient.cancelVenueReserve(tok, uuid) }
                },
                onSuccess = {
                    Toast.makeText(context, "已取消该场馆预约", Toast.LENGTH_SHORT).show()
                    load()
                },
                onError = { err ->
                    Toast.makeText(context, "取消失败：${err.message}", Toast.LENGTH_LONG).show()
                },
            )
        }

        render = {
            holder.removeAllViews()
            val (u, p) = credentials()
            if (u.isBlank() || p.isBlank()) {
                holder.addView(LiquidGlass.accountMissingCard(context, accentCyan, host))
            }
            val hero = LiquidGlass.card(context, tintColor = accentCyan)
            val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            head.addView(
                LiquidGlass.text(context, "我的场馆预约", 15.5f, cyanFg, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            head.addView(LiquidGlass.badge(context, "当前 ${records.length()}", accentCyan))
            hero.addView(head)
            if (statusMsg.isNotBlank()) {
                hero.addView(LiquidGlass.text(context, statusMsg, 12.5f, LiquidGlass.textSecondary(context)))
            }
            hero.addView(LiquidGlass.spacer(context, 8))
            hero.addView(LiquidGlass.pillButton(context, "刷新预约记录", accentCyan) { load() })
            holder.addView(hero)

            if (records.length() > 0) {
                holder.addView(LiquidGlass.sectionTitle(context, "进行中的预约"))
                for (i in 0 until records.length()) {
                    val o = records.optJSONObject(i) ?: continue
                    val card = LiquidGlass.card(context, bottomMarginDp = 8)
                    val title = o.optString("siteName").ifBlank { o.optString("sceneName", "场馆预约") }
                    card.addView(LiquidGlass.text(context, title, 15f, bold = true))
                    val timeText = listOf(
                        o.optString("reserveDate"),
                        o.optString("reserveTime").ifBlank { o.optString("timePeriod") },
                        o.optString("statusName"),
                    ).filter { it.isNotBlank() }.joinToString(" · ")
                    if (timeText.isNotBlank()) {
                        card.addView(LiquidGlass.text(context, timeText, 12.5f, LiquidGlass.textSecondary(context)))
                    }
                    val uuid = o.optString("uuid").trim()
                    if (uuid.isNotBlank()) {
                        card.addView(LiquidGlass.spacer(context, 8))
                        card.addView(LiquidGlass.pillButton(context, "取消预约", accentRed, primary = false) { cancelItem(uuid) })
                    }
                    holder.addView(card)
                }
            }

            if (history.length() > 0) {
                holder.addView(LiquidGlass.sectionTitle(context, "历史预约 (${history.length()})"))
                for (i in 0 until history.length().coerceAtMost(10)) {
                    val o = history.optJSONObject(i) ?: continue
                    val card = LiquidGlass.card(context, padV = 10, bottomMarginDp = 8)
                    val title = o.optString("siteName").ifBlank { o.optString("sceneName", "场馆") }
                    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    row.addView(
                        LiquidGlass.text(context, title, 14f, bold = true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    val st = o.optString("statusName").ifBlank { "已完成" }
                    row.addView(LiquidGlass.badge(context, st, accentGreen))
                    card.addView(row)
                    val desc = listOf(o.optString("reserveDate"), o.optString("reserveTime")).filter { it.isNotBlank() }.joinToString(" ")
                    if (desc.isNotBlank()) {
                        card.addView(LiquidGlass.text(context, desc, 12f, LiquidGlass.textSecondary(context)))
                    }
                    holder.addView(card)
                }
            } else if (statusMsg.isBlank() && records.length() == 0) {
                val empty = LiquidGlass.card(context)
                empty.addView(LiquidGlass.text(context, "暂无场馆预约记录", 13.5f, LiquidGlass.textSecondary(context)))
                holder.addView(empty)
            }
        }

        render()
        load()
        root.addView(holder)
        return root
    }

    // ---------------------------------------------------------------- 主页直观组件

    private fun buildWidget(context: Context): View {
        val reserves = host?.getString(KEY_ACTIVE_RESERVES, "").orEmpty().toIntOrNull()
        val scenes = host?.getString(KEY_LAST_SCENE_COUNT, "").orEmpty().toIntOrNull()
        val value = when {
            reserves != null && reserves > 0 -> "${reserves} 待赴约"
            scenes != null && scenes > 0 -> "${scenes} 场馆"
            else -> "羽/篮/网/泳"
        }
        return LiquidGlass.unifiedWidget(
            context = context,
            title = "智慧场馆",
            value = value,
            subtitle = "原生场地余量查询",
            accentColor = accentCyan,
            valueColor = LiquidGlass.readableAccent(context, accentCyan),
        )
    }

    companion object {
        private const val KEY_VENUE_TOKEN = "venue_token"
        private const val KEY_LAST_SCENE_COUNT = "venue_scene_count"
        private const val KEY_LAST_COURTS_COUNT = "venue_courts_count"
        private const val KEY_ACTIVE_RESERVES = "venue_active_reserves"
    }
}
