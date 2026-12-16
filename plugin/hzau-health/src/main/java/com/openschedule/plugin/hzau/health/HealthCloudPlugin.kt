package com.openschedule.plugin.hzau.health

import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.openschedule.plugin.hzau.shared.HzauCasSession
import com.openschedule.plugin.hzau.shared.HzauLionClient
import com.openschedule.plugin.hzau.shared.HzauParsers
import com.openschedule.plugin.hzau.shared.LionSession
import com.openschedule.plugin.hzau.shared.LiquidGlass
import com.openschedule.plugin.sdk.HostPlugin
import com.openschedule.plugin.sdk.NativeScreen
import com.openschedule.plugin.sdk.NativeWidget
import com.openschedule.plugin.sdk.PluginHost
import org.json.JSONArray
import org.json.JSONObject

/**
 * 华农「健康云与校园跑」原生液态玻璃插件。
 * 自动复用「设置 → 华农统一账号」，移除冗余小字与目标设定，结构化展示跑数、体测单项与体育课。
 */
class HealthCloudPlugin : HostPlugin {

    private var host: PluginHost? = null
    private val accentGreen = Color.parseColor("#16A34A")
    private val accentBlue = Color.parseColor("#0071E3")
    private val accentAmber = Color.parseColor("#D97706")
    private val accentRed = Color.parseColor("#FF3B30")

    override fun onCreate(host: PluginHost) {
        this.host = host
        host.onEvent("campus.account.updated") {
            host.log("检测到统一账号更新")
        }
    }

    override fun onDestroy() {
        host = null
    }

    override fun screens(): List<NativeScreen> = listOf(
        NativeScreen("run", "校园跑", "heart") { ctx -> buildRunScreen(ctx) },
        NativeScreen("test", "体测成绩", "star") { ctx -> buildFitnessScreen(ctx) },
        NativeScreen("pe", "体育与预约", "flag") { ctx -> buildPeOrderScreen(ctx) },
    )

    override fun widgets(): List<NativeWidget> = listOf(
        NativeWidget("run_progress", "校园跑", "heart", columns = 1, rows = 1) { ctx ->
            buildRunWidget(ctx)
        },
    )

    private fun credentials(): Pair<String, String> =
        host?.getString("campus.username", "").orEmpty() to host?.getString("campus.password", "").orEmpty()

    private fun casTgc(): String = host?.getString("campus.cas_tgc", "").orEmpty()

    private fun hasCasAuth(): Boolean {
        val (u, p) = credentials()
        return casTgc().isNotBlank() || (u.isNotBlank() && p.isNotBlank())
    }

    private fun cachedSouthLake(): JSONObject? =
        host?.getString(KEY_CACHE_SOUTHLAKE, null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    private fun cachedTables(key: String): List<List<List<String>>> {
        val raw = host?.getString(key, null) ?: return emptyList()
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

    private fun saveTables(key: String, tables: List<List<List<String>>>) {
        val outer = JSONArray()
        tables.forEach { tbl ->
            val tblArr = JSONArray()
            tbl.forEach { row ->
                val rowArr = JSONArray()
                row.forEach { rowArr.put(it) }
                tblArr.put(rowArr)
            }
            outer.put(tblArr)
        }
        LiquidGlass.safePut(host, key, outer.toString())
    }

    // ---------------------------------------------------------------- 页面 1：校园跑

    private fun buildRunScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var statusMsg = ""
        var autoTriggered = false

        lateinit var render: () -> Unit

        fun syncNow() {
            val (u, p) = credentials()
            if (u.isBlank() || p.isBlank()) {
                LiquidGlass.openSettingsLogin(context, host)
                return
            }
            statusMsg = "同步中..."
            render()
            LiquidGlass.runAsync(
                work = {
                    var token = host?.getString("campus.portal_token", "").orEmpty()
                    if (token.isBlank()) {
                        token = HzauLionClient.login(u, p).portalToken
                        host?.putString("campus.portal_token", token)
                    }
                    val sl = try {
                        HzauLionClient.getSouthLake(LionSession(u, token))
                    } catch (_: Exception) {
                        val refreshed = HzauLionClient.login(u, p)
                        host?.putString("campus.portal_token", refreshed.portalToken)
                        HzauLionClient.getSouthLake(refreshed)
                    }
                    LiquidGlass.safePut(host, KEY_CACHE_SOUTHLAKE, sl.toString())
                    runCatching {
                        saveTables(
                            KEY_CACHE_LAKE_RUN,
                            HzauCasSession.fetchHealthTablesSafe(u, p, "stu_sun_score", casTgc = casTgc()),
                        )
                    }
                    sl
                },
                onSuccess = {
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
            val (u, p) = credentials()
            val data = cachedSouthLake()
            val items = data?.optJSONArray("items")
            val latest = if (items != null && items.length() > 0) items.optJSONObject(0) else null
            val runCountStr = latest?.optString("num")?.let { HzauParsers.formatRunCount(it) } ?: "--"
            val termStr = latest?.optString("term").orEmpty().ifBlank { "最新学期" }
            val greenFg = LiquidGlass.readableAccent(context, accentGreen)

            if (u.isBlank() || p.isBlank()) {
                holder.addView(LiquidGlass.accountMissingCard(context, accentGreen, host))
            }

            val hero = LiquidGlass.card(context, tintColor = accentGreen)
            val headRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            headRow.addView(
                LiquidGlass.text(context, "南湖跑", 14f, greenFg, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            headRow.addView(LiquidGlass.badge(context, termStr, accentGreen))
            hero.addView(headRow)
            hero.addView(LiquidGlass.spacer(context, 4))
            hero.addView(
                LiquidGlass.text(
                    context,
                    if (runCountStr == "--") "--" else "$runCountStr 次",
                    32f,
                    greenFg,
                    bold = true,
                ),
            )
            if (latest != null) {
                val noConc = HzauParsers.formatRunCount(latest.optString("noConcession", "0"))
                val conc = HzauParsers.formatRunCount(latest.optString("concession", "0"))
                val plus = HzauParsers.formatRunCount(latest.optString("plus", "0"))
                hero.addView(LiquidGlass.spacer(context, 10))
                hero.addView(
                    LiquidGlass.metricGrid(
                        context,
                        listOf(
                            Triple("非让步", noConc, accentBlue),
                            Triple("让步", conc, accentGreen),
                            Triple("附加", "+$plus", accentAmber),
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
            hero.addView(LiquidGlass.pillButton(context, "刷新校园跑", accentGreen) { syncNow() })
            holder.addView(hero)

            if (items != null && items.length() > 0) {
                holder.addView(LiquidGlass.sectionTitle(context, "各学期记录"))
                val histCard = LiquidGlass.card(context)
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    if (i > 0) histCard.addView(LiquidGlass.divider(context))
                    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    row.addView(
                        LiquidGlass.text(context, item.optString("term"), 14.5f, bold = true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    val cnt = HzauParsers.formatRunCount(item.optString("num", "0"))
                    row.addView(LiquidGlass.badge(context, "$cnt 次", accentGreen))
                    histCard.addView(row)
                }
                holder.addView(histCard)
            }

            val lake = HzauParsers.parseLakeRun(cachedTables(KEY_CACHE_LAKE_RUN))
            if (lake.ruleDate.isNotBlank() || lake.ruleTime.isNotBlank() || lake.ruleDistance.isNotBlank()) {
                holder.addView(LiquidGlass.sectionTitle(context, "本学期打卡要求"))
                val ruleCard = LiquidGlass.card(context)
                if (lake.ruleDate.isNotBlank()) {
                    ruleCard.addView(LiquidGlass.text(context, "日期：${lake.ruleDate}", 13.5f))
                }
                if (lake.ruleTime.isNotBlank()) {
                    ruleCard.addView(LiquidGlass.text(context, "时段：${lake.ruleTime}", 13.5f))
                }
                if (lake.ruleDistance.isNotBlank()) {
                    ruleCard.addView(LiquidGlass.text(context, "里程：${lake.ruleDistance}", 13.5f))
                }
                holder.addView(ruleCard)
            }
        }

        render()
        if (cachedSouthLake() == null && credentials().first.isNotBlank() && !autoTriggered) {
            autoTriggered = true
            syncNow()
        }
        root.addView(holder)
        return root
    }

    // ---------------------------------------------------------------- 页面 2：体测成绩（全结构化展示）

    private fun buildFitnessScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val initialParsed = HzauParsers.parseHealthTest(cachedTables(KEY_CACHE_TEST_SCORES))
        val curCalYear = java.time.LocalDate.now().year
        var availableYears = initialParsed.availableYears.ifEmpty {
            listOf(curCalYear.toString(), (curCalYear - 1).toString(), (curCalYear - 2).toString())
        }
        var selectedYearLabel = "最新年度"
        var statusMsg = ""
        var autoTriggered = false
        var isLoading = false
        var activeSeq = 0
        var activeYearArg = ""
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        fun yearChoices(): List<String> = listOf("最新年度") + availableYears

        fun yearArgFor(label: String): String =
            if (label == "最新年度") "" else HzauParsers.fitnessYearParam(label)

        fun cacheKeyFor(yearArg: String): String =
            if (yearArg.isBlank()) KEY_CACHE_TEST_SCORES else "${KEY_CACHE_TEST_SCORES}_$yearArg"

        lateinit var render: () -> Unit

        fun fetchTest(force: Boolean = false) {
            val (u, p) = credentials()
            val tgc = casTgc()
            if (tgc.isBlank() && (u.isBlank() || p.isBlank())) {
                LiquidGlass.openSettingsLogin(context, host)
                return
            }
            val yearArg = yearArgFor(selectedYearLabel)
            if (isLoading && yearArg == activeYearArg && !force) return
            val mySeq = ++activeSeq
            activeYearArg = yearArg
            isLoading = true
            statusMsg = "正在加载..."
            render()
            LiquidGlass.runAsync(
                work = {
                    HzauCasSession.fetchHealthTablesSafe(u, p, "stu_ht_score", yearArg, casTgc = tgc)
                },
                onSuccess = { tables ->
                    if (mySeq != activeSeq) return@runAsync
                    isLoading = false
                    val parsed = HzauParsers.parseHealthTest(tables)
                    if (parsed.availableYears.isNotEmpty()) {
                        availableYears = parsed.availableYears
                        if (selectedYearLabel != "最新年度" && selectedYearLabel !in availableYears) {
                            selectedYearLabel = "最新年度"
                        }
                    }
                    if (parsed.totalScore.isNotBlank() || parsed.items.isNotEmpty()) {
                        saveTables(cacheKeyFor(yearArg), tables)
                        // 同步写入实际测试年度对应的缓存键，确保「最新年度」与具体年份卡片完全一致
                        val actualArg = HzauParsers.fitnessYearParam(parsed.year)
                        if (actualArg.isNotBlank() && actualArg != yearArg) {
                            saveTables(cacheKeyFor(actualArg), tables)
                        }
                        statusMsg = ""
                    } else {
                        statusMsg = "该年度暂无体测成绩"
                    }
                    render()
                },
                onError = { err ->
                    if (mySeq != activeSeq) return@runAsync
                    isLoading = false
                    statusMsg = "加载失败：${err.message}"
                    render()
                },
            )
        }

        render = {
            holder.removeAllViews()
            if (!hasCasAuth()) {
                holder.addView(LiquidGlass.accountMissingCard(context, accentBlue, host))
            }

            val choices = yearChoices()
            val selectedYearIdx = choices.indexOf(selectedYearLabel).coerceAtLeast(0)
            val curYearArg = yearArgFor(choices[selectedYearIdx])
            val cachedForYear = cachedTables(cacheKeyFor(curYearArg))
                .ifEmpty { if (curYearArg.isBlank()) cachedTables(KEY_CACHE_TEST_SCORES) else emptyList() }
            val summary = HzauParsers.parseHealthTest(cachedForYear)
            val blueFg = LiquidGlass.readableAccent(context, accentBlue)

            val topCard = LiquidGlass.card(context, tintColor = accentBlue)
            val headRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            headRow.addView(
                LiquidGlass.text(
                    context,
                    if (summary.year.isNotBlank()) "${summary.year} 年度体测" else "体质测试成绩",
                    15f,
                    blueFg,
                    bold = true,
                ),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (summary.level.isNotBlank()) {
                val lvColor = levelColor(summary.level)
                headRow.addView(LiquidGlass.badge(context, summary.level, lvColor))
            }
            topCard.addView(headRow)

            if (summary.totalScore.isNotBlank()) {
                topCard.addView(LiquidGlass.spacer(context, 8))
                topCard.addView(
                    LiquidGlass.metricGrid(
                        context,
                        listOf(
                            Triple("总评成绩", summary.totalScore, levelColor(summary.level)),
                            Triple("身高", summary.height.ifBlank { "--" }, accentBlue),
                            Triple("体重", summary.weight.ifBlank { "--" }, accentGreen),
                        ),
                    ),
                )
            }
            topCard.addView(LiquidGlass.spacer(context, 10))
            topCard.addView(
                LiquidGlass.chipRow(context, choices, selectedYearIdx, accentBlue) { idx ->
                    val nextLabel = choices.getOrElse(idx) { "最新年度" }
                    if (selectedYearLabel != nextLabel) {
                        selectedYearLabel = nextLabel
                        fetchTest(force = true)
                    } else if (!isLoading) {
                        fetchTest(force = false)
                    }
                },
            )
            if (statusMsg.isNotBlank()) {
                topCard.addView(LiquidGlass.text(context, statusMsg, 12.5f, LiquidGlass.textSecondary(context)))
            }
            topCard.addView(LiquidGlass.spacer(context, 6))
            topCard.addView(
                LiquidGlass.pillButton(
                    context,
                    if (isLoading) "加载中..." else "刷新体测成绩",
                    accentBlue,
                ) { if (!isLoading) fetchTest(force = false) },
            )
            holder.addView(topCard)

            if (summary.items.isNotEmpty()) {
                holder.addView(LiquidGlass.sectionTitle(context, "单项明细"))
                summary.items.forEach { item ->
                    val card = LiquidGlass.card(context, padV = 11, bottomMarginDp = 8)
                    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    val left = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    left.addView(LiquidGlass.text(context, item.name, 14.5f, bold = true))
                    left.addView(
                        LiquidGlass.text(
                            context,
                            "实测 ${item.result.ifBlank { "--" }} · 得分 ${item.score.ifBlank { "--" }}",
                            13f,
                            LiquidGlass.textSecondary(context),
                        ),
                    )
                    row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    if (item.level.isNotBlank()) {
                        row.addView(LiquidGlass.badge(context, item.level, levelColor(item.level)))
                    }
                    card.addView(row)
                    holder.addView(card)
                }
            }
        }

        render()
        if (cachedTables(KEY_CACHE_TEST_SCORES).isEmpty() && credentials().first.isNotBlank() && !autoTriggered) {
            autoTriggered = true
            fetchTest()
        }
        root.addView(holder)
        return root
    }

    // ---------------------------------------------------------------- 页面 3：体育课与体测预约

    private fun buildPeOrderScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var statusMsg = ""
        var autoTriggered = false

        lateinit var render: () -> Unit

        fun fetchPeAndOrder() {
            val (u, p) = credentials()
            val tgc = casTgc()
            if (tgc.isBlank() && (u.isBlank() || p.isBlank())) {
                LiquidGlass.openSettingsLogin(context, host)
                return
            }
            statusMsg = "刷新中..."
            render()
            LiquidGlass.runAsync(
                work = {
                    saveTables(KEY_CACHE_PE_SCORES, HzauCasSession.fetchHealthTablesSafe(u, p, "stu_pe_score", casTgc = tgc))
                    saveTables(KEY_CACHE_TEST_ORDERS, HzauCasSession.fetchHealthTablesSafe(u, p, "stu_ht_order", casTgc = tgc))
                },
                onSuccess = {
                    statusMsg = ""
                    render()
                },
                onError = { err ->
                    statusMsg = "刷新失败：${err.message}"
                    render()
                },
            )
        }

        render = {
            holder.removeAllViews()
            if (!hasCasAuth()) {
                holder.addView(LiquidGlass.accountMissingCard(context, accentGreen, host))
            }

            val btnCard = LiquidGlass.card(context)
            if (statusMsg.isNotBlank()) {
                btnCard.addView(LiquidGlass.text(context, statusMsg, 12.5f, LiquidGlass.textSecondary(context)))
                btnCard.addView(LiquidGlass.spacer(context, 6))
            }
            btnCard.addView(LiquidGlass.pillButton(context, "刷新体育课与体测预约", accentGreen) { fetchPeAndOrder() })
            holder.addView(btnCard)

            val peScores = HzauParsers.parsePeScores(cachedTables(KEY_CACHE_PE_SCORES))
            if (peScores.isNotEmpty()) {
                holder.addView(LiquidGlass.sectionTitle(context, "体育课程成绩"))
                peScores.forEach { pe ->
                    val card = LiquidGlass.card(context, padV = 11, bottomMarginDp = 8)
                    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    val left = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    left.addView(LiquidGlass.text(context, pe.courseName, 14.5f, bold = true))
                    left.addView(
                        LiquidGlass.text(
                            context,
                            "${pe.term} · ${pe.teacher} · ${pe.score} 分",
                            13f,
                            LiquidGlass.textSecondary(context),
                        ),
                    )
                    row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    row.addView(LiquidGlass.badge(context, pe.level, levelColor(pe.level)))
                    card.addView(row)
                    holder.addView(card)
                }
            }

            val orders = HzauParsers.parseTestOrders(cachedTables(KEY_CACHE_TEST_ORDERS))
            holder.addView(LiquidGlass.sectionTitle(context, "体测预约"))
            val ordCard = LiquidGlass.card(context)
            if (orders.isEmpty()) {
                ordCard.addView(LiquidGlass.text(context, "当前无待参加体测预约", 13.5f, LiquidGlass.textSecondary(context)))
            } else {
                orders.forEachIndexed { idx, (title, cells) ->
                    if (idx > 0) ordCard.addView(LiquidGlass.divider(context))
                    ordCard.addView(LiquidGlass.text(context, title, 13.5f, bold = true))
                    ordCard.addView(LiquidGlass.text(context, cells.filter { it.isNotBlank() }.joinToString(" · "), 12.5f, LiquidGlass.textSecondary(context)))
                }
            }
            holder.addView(ordCard)
        }

        render()
        if (cachedTables(KEY_CACHE_PE_SCORES).isEmpty() && credentials().first.isNotBlank() && !autoTriggered) {
            autoTriggered = true
            fetchPeAndOrder()
        }
        root.addView(holder)
        return root
    }

    // ---------------------------------------------------------------- 主页极简直观组件

    private fun buildRunWidget(context: Context): View {
        val fg = LiquidGlass.readableAccent(context, accentGreen)
        val latest = cachedSouthLake()?.optJSONArray("items")?.optJSONObject(0)
        val count = latest?.optString("num")?.let { HzauParsers.formatRunCount(it) }
        val term = latest?.optString("term").orEmpty()
        return LiquidGlass.unifiedWidget(
            context = context,
            title = "南湖跑",
            value = if (count != null) "$count 次" else "未同步",
            subtitle = term,
            accentColor = accentGreen,
            valueColor = fg,
        )
    }

    private fun levelColor(level: String): Int = when {
        level.contains("优") || level.contains("良") || level.contains("正常") -> accentGreen
        level.contains("及格") || level.contains("中") -> accentBlue
        level.contains("不及格") || level.contains("肥胖") -> accentRed
        else -> accentAmber
    }

    companion object {
        private const val KEY_CACHE_SOUTHLAKE = "cache_southlake"
        private const val KEY_CACHE_LAKE_RUN = "cache_lake_run"
        private const val KEY_CACHE_TEST_SCORES = "cache_test_scores_v2"
        private const val KEY_CACHE_PE_SCORES = "cache_pe_scores"
        private const val KEY_CACHE_TEST_ORDERS = "cache_test_orders"
    }
}
