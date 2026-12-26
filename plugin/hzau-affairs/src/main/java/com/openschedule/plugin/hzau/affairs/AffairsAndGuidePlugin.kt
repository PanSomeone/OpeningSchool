package com.openschedule.plugin.hzau.affairs

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import com.openschedule.plugin.hzau.shared.HzauCasSession
import com.openschedule.plugin.hzau.shared.HzauLionClient
import com.openschedule.plugin.hzau.shared.HzauParsers
import com.openschedule.plugin.hzau.shared.LiquidGlass
import com.openschedule.plugin.sdk.HostPlugin
import com.openschedule.plugin.sdk.NativeScreen
import com.openschedule.plugin.sdk.NativeWidget
import com.openschedule.plugin.sdk.PluginHost
import org.json.JSONArray
import org.json.JSONObject

/**
 * 华农「学工请假与狮山指南」原生液态玻璃插件。
 * - 自动读取设置里的统一校园账号；
 * - 正确解析新学工 applylist.zf (data.rows) 与指南正文 context；
 * - 零冗余解释性小字。
 */
class AffairsAndGuidePlugin : HostPlugin {

    private var host: PluginHost? = null
    private val accentRose = Color.parseColor("#E11D48")
    private val accentBlue = Color.parseColor("#0071E3")
    private val accentGreen = Color.parseColor("#16A34A")

    private val logisticsLinks = listOf(
        "新学工请假大厅" to "https://bkxgxt.hzau.edu.cn/",
        "校园维修报修" to "https://bx.hzau.edu.cn/wxweb/",
        "学生公寓服务" to "https://gyxc.hzau.edu.cn/homedl/sso-client/index",
        "西苑速购商城" to "https://shop.hzau.edu.cn/",
        "智慧食安公示" to "https://zhsa.hzau.edu.cn/Easy7/#/",
    )

    override fun onCreate(host: PluginHost) {
        this.host = host
    }

    override fun onDestroy() {
        host = null
    }

    override fun screens(): List<NativeScreen> = listOf(
        NativeScreen("leave", "请假与后勤", "list") { ctx -> buildLeaveLogisticsScreen(ctx) },
        NativeScreen("repair", "宿舍报修", "bolt") { ctx -> buildRepairScreen(ctx) },
        NativeScreen("guides", "生活指南", "book") { ctx -> buildGuidesScreen(ctx) },
        NativeScreen("clubs", "社团广场", "apps") { ctx -> buildClubsScreen(ctx) },
    )

    override fun widgets(): List<NativeWidget> = listOf(
        NativeWidget("affairs_quick", "请假事务", "list", columns = 1, rows = 1) { ctx ->
            buildWidget(ctx)
        },
    )

    private fun credentials(): Pair<String, String> =
        host?.getString("campus.username", "").orEmpty() to host?.getString("campus.password", "").orEmpty()

    private fun casTgc(): String = host?.getString("campus.cas_tgc", "").orEmpty()

    private fun hasCasAuth(): Boolean {
        val (u, p) = credentials()
        return casTgc().isNotBlank() || (u.isNotBlank() && p.isNotBlank())
    }

    // ---------------------------------------------------------------- 页面：宿舍报修 (bx.hzau.edu.cn)

    private fun buildRepairScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val resultBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val blueFg = LiquidGlass.readableAccent(context, accentBlue)

        if (!hasCasAuth()) {
            root.addView(LiquidGlass.accountMissingCard(context, accentBlue, host))
        }

        val hero = LiquidGlass.card(context, tintColor = accentBlue)
        hero.addView(LiquidGlass.text(context, "宿舍报修与进度", 15.5f, blueFg, bold = true))
        hero.addView(LiquidGlass.spacer(context, 8))
        val status = LiquidGlass.text(context, "", 12.5f, LiquidGlass.textSecondary(context))

        val btnRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(
            LiquidGlass.pillButton(context, "我的报修", accentBlue) {
                val (u, p) = credentials()
                val tgc = casTgc()
                if (tgc.isBlank() && (u.isBlank() || p.isBlank())) {
                    LiquidGlass.openSettingsLogin(context, host)
                    return@pillButton
                }
                status.text = "查询报修记录..."
                LiquidGlass.runAsync(
                    work = {
                        val cas = HzauCasSession()
                        cas.loginOrRestore(u, p, tgc)
                        HzauParsers.parseRepairTickets(cas.fetchMyRepairs(u))
                    },
                    onSuccess = { tickets ->
                        status.text = "共 ${tickets.size} 条报修单"
                        resultBox.removeAllViews()
                        if (tickets.isEmpty()) {
                            val empty = LiquidGlass.card(context)
                            empty.addView(LiquidGlass.text(context, "暂无宿舍报修记录", 13.5f, LiquidGlass.textSecondary(context)))
                            resultBox.addView(empty)
                            return@runAsync
                        }
                        tickets.forEach { t ->
                            val card = LiquidGlass.card(context, padV = 12, bottomMarginDp = 8)
                            val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                            top.addView(
                                LiquidGlass.text(context, t.content, 14.5f, bold = true),
                                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                            )
                            top.addView(
                                LiquidGlass.badge(
                                    context,
                                    t.statusLabel,
                                    if (t.statusLabel.contains("完成") || t.statusLabel.contains("结")) accentGreen else accentBlue,
                                ),
                            )
                            card.addView(top)
                            val meta = listOf(t.location, t.submitTime)
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                            if (meta.isNotBlank()) {
                                card.addView(
                                    LiquidGlass.text(context, meta, 12.5f, LiquidGlass.textSecondary(context))
                                        .apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
                                )
                            }
                            resultBox.addView(card)
                        }
                    },
                    onError = { err -> status.text = "查询失败：${err.message}" },
                )
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        btnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 8), 1) })
        btnRow.addView(
            LiquidGlass.pillButton(context, "发起报修", accentGreen, primary = false) {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://bx.hzau.edu.cn/wxweb/")).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        },
                    )
                }.onFailure {
                    Toast.makeText(context, "无法打开浏览器", Toast.LENGTH_SHORT).show()
                }
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        hero.addView(btnRow)
        hero.addView(status.apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) })

        root.addView(hero)
        root.addView(resultBox)
        return root
    }

    // ---------------------------------------------------------------- 页面 1：学工请假 + 后勤入口

    private fun buildLeaveLogisticsScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val resultBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val roseFg = LiquidGlass.readableAccent(context, accentRose)
        if (!hasCasAuth()) {
            root.addView(LiquidGlass.accountMissingCard(context, accentRose, host))
        }

        val card = LiquidGlass.card(context, tintColor = accentRose)
        card.addView(LiquidGlass.text(context, "新学工请假与审批", 15.5f, roseFg, bold = true))
        card.addView(LiquidGlass.spacer(context, 8))
        val kwEdit = LiquidGlass.input(context, "服务关键词（留空查全部）", "请假")
        val status = LiquidGlass.text(context, "", 12.5f, LiquidGlass.textSecondary(context))
        card.addView(kwEdit)
        card.addView(LiquidGlass.spacer(context, 10))

        val btnRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(
            LiquidGlass.pillButton(context, "学工服务", accentRose) {
                val (u, p) = credentials()
                val tgc = casTgc()
                if (tgc.isBlank() && (u.isBlank() || p.isBlank())) {
                    LiquidGlass.openSettingsLogin(context, host)
                    return@pillButton
                }
                val kw = kwEdit.text.toString().trim()
                status.text = "查询中..."
                LiquidGlass.runAsync(
                    work = {
                        val cas = HzauCasSession()
                        cas.loginOrRestore(u, p, tgc)
                        cas.fetchXgxtServices(kw)
                    },
                    onSuccess = { arr ->
                        status.text = "共 ${arr.length()} 项服务"
                        resultBox.removeAllViews()
                        val listCard = LiquidGlass.card(context)
                        for (i in 0 until arr.length().coerceAtMost(30)) {
                            val item = arr.optJSONObject(i) ?: continue
                            if (i > 0) listCard.addView(LiquidGlass.divider(context))
                            listCard.addView(LiquidGlass.text(context, item.optString("fwmc"), 14.5f, bold = true))
                            val sub = listOf(item.optString("fwjc"), item.optString("kfsj"))
                                .filter { it.isNotBlank() && it != "null" }
                                .joinToString(" · ")
                            if (sub.isNotBlank()) listCard.addView(LiquidGlass.text(context, sub, 12.5f, LiquidGlass.textSecondary(context)))
                        }
                        if (arr.length() == 0) {
                            listCard.addView(LiquidGlass.text(context, "未匹配到相关学工服务", 13.5f, LiquidGlass.textSecondary(context)))
                        }
                        resultBox.addView(listCard)
                    },
                    onError = { err -> status.text = "查询失败：${err.message}" },
                )
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        btnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 8), 1) })
        btnRow.addView(
            LiquidGlass.pillButton(context, "审批进度", accentBlue, primary = false) {
                val (u, p) = credentials()
                val tgc = casTgc()
                if (tgc.isBlank() && (u.isBlank() || p.isBlank())) {
                    LiquidGlass.openSettingsLogin(context, host)
                    return@pillButton
                }
                status.text = "加载中..."
                LiquidGlass.runAsync(
                    work = {
                        val cas = HzauCasSession()
                        cas.loginOrRestore(u, p, tgc)
                        cas.fetchXgxtApplications()
                    },
                    onSuccess = { obj ->
                        val rows = obj.optJSONObject("data")?.optJSONArray("rows")
                            ?: obj.optJSONArray("items")
                            ?: obj.optJSONArray("list")
                            ?: JSONArray()
                        status.text = "审批记录 ${rows.length()} 条"
                        resultBox.removeAllViews()
                        val listCard = LiquidGlass.card(context)
                        if (rows.length() == 0) {
                            listCard.addView(LiquidGlass.text(context, "当前无在办审批记录", 13.5f, LiquidGlass.textSecondary(context)))
                        } else {
                            for (i in 0 until rows.length()) {
                                val itObj = rows.optJSONObject(i) ?: continue
                                if (i > 0) listCard.addView(LiquidGlass.divider(context))
                                val name = itObj.optString("BIZ_NAME")
                                    .ifBlank { itObj.optString("fwmc") }
                                    .ifBlank { "事务申请" }
                                val st = itObj.optString("FLOWSTATUS").ifBlank { "进行中" }
                                val act = itObj.optString("ACTNAME")
                                val time = itObj.optString("CREATE_TIME").ifBlank { itObj.optString("sqsj") }
                                val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                                row.addView(
                                    LiquidGlass.text(context, name, 14.5f, bold = true),
                                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                                )
                                row.addView(LiquidGlass.badge(context, st, accentBlue))
                                listCard.addView(row)
                                val sub = listOf(itObj.optString("GROUP_NAME"), act, time)
                                    .filter { s -> s.isNotBlank() && s != "null" }
                                    .joinToString(" · ")
                                if (sub.isNotBlank()) {
                                    listCard.addView(LiquidGlass.text(context, sub, 12.5f, LiquidGlass.textSecondary(context)))
                                }
                            }
                        }
                        resultBox.addView(listCard)
                    },
                    onError = { err -> status.text = "加载失败：${err.message}" },
                )
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        card.addView(btnRow)
        card.addView(status.apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) })

        root.addView(card)
        root.addView(resultBox)

        root.addView(LiquidGlass.sectionTitle(context, "校园服务直达"))
        val linksCard = LiquidGlass.card(context)
        logisticsLinks.forEachIndexed { idx, (title, url) ->
            if (idx > 0) linksCard.addView(LiquidGlass.divider(context))
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(
                LiquidGlass.text(context, title, 14.5f, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            row.addView(
                LiquidGlass.pillButton(context, "进入", accentBlue, primary = false) {
                    LiquidGlass.openUrl(context, url)
                },
            )
            linksCard.addView(row)
        }
        root.addView(linksCard)
        return root
    }

    // ---------------------------------------------------------------- 页面 2：免登录校园生活指南

    private fun buildGuidesScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var guides: JSONArray? = host?.getString(KEY_CACHE_GUIDES, null)?.let { runCatching { JSONArray(it) }.getOrNull() }
        var status = ""
        val greenFg = LiquidGlass.readableAccent(context, accentGreen)

        lateinit var render: () -> Unit

        fun load() {
            status = "加载中..."
            render()
            LiquidGlass.runAsync(
                work = { HzauLionClient.getGuides() },
                onSuccess = { arr ->
                    guides = arr
                    LiquidGlass.safePut(host, KEY_CACHE_GUIDES, arr.toString())
                    status = ""
                    render()
                },
                onError = { err ->
                    status = "加载失败：${err.message}"
                    render()
                },
            )
        }

        render = {
            holder.removeAllViews()
            val top = LiquidGlass.card(context, tintColor = accentGreen)
            top.addView(LiquidGlass.text(context, "狮山生活指南", 15.5f, greenFg, bold = true))
            if (status.isNotBlank()) {
                top.addView(LiquidGlass.text(context, status, 12.5f, LiquidGlass.textSecondary(context)))
            }
            top.addView(LiquidGlass.spacer(context, 8))
            top.addView(LiquidGlass.pillButton(context, "刷新指南", accentGreen) { load() })
            holder.addView(top)

            val arr = guides
            if (arr != null && arr.length() > 0) {
                for (i in 0 until arr.length().coerceAtMost(30)) {
                    val g = arr.optJSONObject(i) ?: continue
                    val card = LiquidGlass.card(context, padV = 12, bottomMarginDp = 8)
                    val title = g.optString("name").ifBlank { g.optString("title") }
                    val id = g.optString("id")
                    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    row.addView(
                        LiquidGlass.text(context, title, 15f, bold = true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    val detailBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    if (id.isNotBlank()) {
                        row.addView(
                            LiquidGlass.pillButton(context, "阅读", accentGreen, primary = false) {
                                detailBox.removeAllViews()
                                detailBox.addView(LiquidGlass.text(context, "加载中...", 12f, LiquidGlass.textMuted(context)))
                                LiquidGlass.runAsync(
                                    work = { HzauLionClient.getGuideDetail(id) },
                                    onSuccess = { d ->
                                        detailBox.removeAllViews()
                                        detailBox.addView(LiquidGlass.divider(context))
                                        val rawBody = d.optString("context")
                                            .ifBlank { d.optString("content") }
                                            .ifBlank { d.optString("detail") }
                                        val extraImgs = buildString {
                                            listOf("img", "image", "pic", "cover", "imageUrl").forEach { key ->
                                                val imgUrl = d.optString(key).trim()
                                                if (imgUrl.startsWith("http") && !rawBody.contains(imgUrl)) {
                                                    append("<img src=\"").append(imgUrl).append("\" />")
                                                }
                                            }
                                            val imgsArr = d.optJSONArray("images")
                                            if (imgsArr != null) {
                                                for (k in 0 until imgsArr.length()) {
                                                    val u = imgsArr.optString(k).trim()
                                                    if (u.startsWith("http") && !rawBody.contains(u)) {
                                                        append("<img src=\"").append(u).append("\" />")
                                                    }
                                                }
                                            }
                                        }
                                        val combined = (extraImgs + rawBody).trim()
                                        if (combined.isBlank()) {
                                            detailBox.addView(LiquidGlass.text(context, "暂无正文", 13.5f))
                                        } else {
                                            detailBox.addView(
                                                LiquidGlass.richHtmlView(
                                                    context = context,
                                                    rawHtml = combined,
                                                    baseUrl = "https://lion.hzau.edu.cn/",
                                                    heightDp = 420,
                                                ),
                                            )
                                        }
                                    },
                                    onError = { err ->
                                        detailBox.removeAllViews()
                                        detailBox.addView(LiquidGlass.text(context, "加载失败：${err.message}", 12f, accentRose))
                                    },
                                )
                            },
                        )
                    }
                    card.addView(row)
                    card.addView(detailBox)
                    holder.addView(card)
                }
            }
        }

        render()
        load()
        root.addView(holder)
        return root
    }

    // ---------------------------------------------------------------- 页面 3：免登录华农社团广场

    private fun buildClubsScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var clubsRaw: JSONArray? = host?.getString(KEY_CACHE_CLUBS, null)?.let { runCatching { JSONArray(it) }.getOrNull() }
        var status = ""
        val blueFg = LiquidGlass.readableAccent(context, accentBlue)

        lateinit var render: () -> Unit

        fun load() {
            status = "加载中..."
            render()
            LiquidGlass.runAsync(
                work = { HzauLionClient.getClubs() },
                onSuccess = { arr ->
                    clubsRaw = arr
                    LiquidGlass.safePut(host, KEY_CACHE_CLUBS, arr.toString())
                    status = ""
                    render()
                },
                onError = { err ->
                    status = "加载失败：${err.message}"
                    render()
                },
            )
        }

        render = {
            holder.removeAllViews()
            val top = LiquidGlass.card(context, tintColor = accentBlue)
            top.addView(LiquidGlass.text(context, "华农社团", 15.5f, blueFg, bold = true))
            if (status.isNotBlank()) {
                top.addView(LiquidGlass.text(context, status, 12.5f, LiquidGlass.textSecondary(context)))
            }
            top.addView(LiquidGlass.spacer(context, 8))
            top.addView(LiquidGlass.pillButton(context, "刷新社团", accentBlue) { load() })
            holder.addView(top)

            val flat = mutableListOf<JSONObject>()
            val raw = clubsRaw
            if (raw != null) {
                for (i in 0 until raw.length()) {
                    val elem = raw.opt(i)
                    if (elem is JSONArray) {
                        for (j in 0 until elem.length()) elem.optJSONObject(j)?.let { flat += it }
                    } else if (elem is JSONObject) {
                        flat += elem
                    }
                }
            }
            if (flat.isNotEmpty()) {
                val listCard = LiquidGlass.card(context)
                flat.take(50).forEachIndexed { idx, c ->
                    if (idx > 0) listCard.addView(LiquidGlass.divider(context))
                    val name = c.optString("name").ifBlank { c.optString("clubName") }
                    listCard.addView(LiquidGlass.text(context, name, 14.5f, bold = true))
                }
                holder.addView(listCard)
            }
        }

        render()
        load()
        root.addView(holder)
        return root
    }

    private fun buildWidget(context: Context): View =
        LiquidGlass.unifiedWidget(
            context = context,
            title = "校园事务",
            value = "请假 · 报修",
            subtitle = "指南 · 百团",
            accentColor = accentRose,
            valueColor = LiquidGlass.readableAccent(context, accentRose),
        )

    companion object {
        private const val KEY_CACHE_GUIDES = "cache_guides"
        private const val KEY_CACHE_CLUBS = "cache_clubs"
    }
}
