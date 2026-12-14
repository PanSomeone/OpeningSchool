package com.openschedule.plugin.hzau.exams

import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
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
 * 华农「考试与蹭课助手」原生液态玻璃插件。
 * - 自动读取设置里的统一校园账号；
 * - 未开始考试完整展示并支持一键「加入课表」（日程表），已结束考试默认自动收起；
 * - 全校蹭课按真实字段展示。
 */
class ExamsPlugin : HostPlugin {

    private var host: PluginHost? = null
    private val accentBlue = Color.parseColor("#2563EB")
    private val accentAmber = Color.parseColor("#D97706")
    private val accentGreen = Color.parseColor("#16A34A")

    override fun onCreate(host: PluginHost) {
        this.host = host
    }

    override fun onDestroy() {
        host = null
    }

    override fun screens(): List<NativeScreen> = listOf(
        NativeScreen("exams", "考试安排", "school") { ctx -> buildExamsScreen(ctx) },
        NativeScreen("rub", "全校蹭课", "explore") { ctx -> buildRubScreen(ctx) },
    )

    override fun widgets(): List<NativeWidget> = listOf(
        NativeWidget("exam_next", "下一场考试", "school", columns = 1, rows = 1) { ctx ->
            buildExamWidget(ctx)
        },
    )

    private fun credentials(): Pair<String, String> =
        host?.getString("campus.username", "").orEmpty() to host?.getString("campus.password", "").orEmpty()

    private fun cachedExams(): JSONArray? =
        host?.getString(KEY_CACHE_EXAMS, null)?.let { runCatching { JSONArray(it) }.getOrNull() }

    private fun emitAddExamToTimetable(e: HzauParsers.ExamEntry) {
        if (e.dateStr.isBlank() || e.startTime.isBlank()) return
        val cleanCourse = e.courseName.trim()
            .removePrefix("【考试】")
            .removePrefix("[考试]")
            .trim()
        val payload = JSONObject()
            .put("name", "【考试】$cleanCourse")
            .put("location", listOf(e.room, if (e.seat.isNotBlank()) "座${e.seat}" else "").filter { it.isNotBlank() }.joinToString(" "))
            .put("teacher", e.examType.ifBlank { "考试" })
            .put("note", "考试时间 ${e.rawTime}")
            .put("date", e.dateStr)
            .put("startTime", e.startTime)
            .put("endTime", e.endTime.ifBlank { e.startTime })
        host?.emit("timetable.add_course", payload.toString())
    }

    // ---------------------------------------------------------------- 页面 1：考试安排（未开始完整展示 + 已结束默认收起 + 加入课表）

    private fun buildExamsScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var finishedExpanded = false
        var statusMsg = ""
        var autoTriggered = false

        lateinit var render: () -> Unit

        fun syncExams() {
            val (u, p) = credentials()
            if (u.isBlank() || p.isBlank()) {
                LiquidGlass.openSettingsLogin(context, host)
                return
            }
            statusMsg = "正在同步考试安排..."
            render()
            LiquidGlass.runAsync(
                work = {
                    var token = host?.getString("campus.portal_token", "").orEmpty()
                    var jwxt = host?.getString("campus.jwxt_token", "").orEmpty()
                    if (token.isBlank()) {
                        token = HzauLionClient.login(u, p).portalToken
                        host?.putString("campus.portal_token", token)
                    }
                    var session = LionSession(u, token, jwxt)
                    val (arr, newJwxt) = try {
                        HzauLionClient.getExams(session)
                    } catch (_: Exception) {
                        session = HzauLionClient.login(u, p)
                        host?.putString("campus.portal_token", session.portalToken)
                        HzauLionClient.getExams(session)
                    }
                    host?.putString("campus.jwxt_token", newJwxt)
                    LiquidGlass.safePut(host, "campus.exams_json", arr.toString())
                    LiquidGlass.safePut(host, KEY_CACHE_EXAMS, arr.toString())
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
            if (u.isBlank() || p.isBlank()) {
                holder.addView(LiquidGlass.accountMissingCard(context, accentAmber, host))
            }

            val exams = cachedExams()
            val split = if (exams != null) HzauParsers.parseExamSchedule(exams) else HzauParsers.ExamSplit(emptyList(), emptyList())
            val amberFg = LiquidGlass.readableAccent(context, accentAmber)

            val hero = LiquidGlass.card(context, tintColor = accentAmber)
            val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            head.addView(
                LiquidGlass.text(context, "待考 ${split.upcoming.size} 场", 16f, amberFg, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (split.finished.isNotEmpty()) {
                head.addView(LiquidGlass.badge(context, "已结束 ${split.finished.size}", accentGreen))
            }
            hero.addView(head)
            if (statusMsg.isNotBlank()) {
                hero.addView(
                    LiquidGlass.text(context, statusMsg, 12.5f, LiquidGlass.textSecondary(context))
                        .apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
                )
            }
            hero.addView(LiquidGlass.spacer(context, 10))
            val btnRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            btnRow.addView(
                LiquidGlass.pillButton(context, "刷新考试", accentAmber) { syncExams() },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (split.upcoming.isNotEmpty()) {
                btnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LiquidGlass.dp(context, 8), 1) })
                btnRow.addView(
                    LiquidGlass.pillButton(context, "全部加入课表", accentBlue, primary = false) {
                        split.upcoming.forEach { emitAddExamToTimetable(it) }
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
            }
            hero.addView(btnRow)
            holder.addView(hero)

            // 1. 未开始考试（完整展示 + 单独加入课表）
            if (split.upcoming.isNotEmpty()) {
                holder.addView(LiquidGlass.sectionTitle(context, "即将考试"))
                split.upcoming.forEach { e ->
                    val card = LiquidGlass.card(context, bottomMarginDp = 10)
                    val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    top.addView(
                        LiquidGlass.text(context, e.courseName, 16f, bold = true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    val dLabel = when {
                        e.daysUntil == null -> e.examType
                        e.daysUntil <= 0 -> "今天"
                        else -> "${e.daysUntil} 天后"
                    }
                    top.addView(LiquidGlass.badge(context, dLabel, accentAmber))
                    card.addView(top)
                    card.addView(
                        LiquidGlass.text(context, "时间：${e.rawTime}", 13.5f, LiquidGlass.textPrimary(context))
                            .apply { setPadding(0, LiquidGlass.dp(context, 6), 0, LiquidGlass.dp(context, 2)) },
                    )
                    val place = listOf(e.room, if (e.seat.isNotBlank()) "座位 ${e.seat}" else "", e.examType)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    card.addView(LiquidGlass.text(context, place, 13f, LiquidGlass.textSecondary(context)))
                    if (e.dateStr.isNotBlank()) {
                        card.addView(LiquidGlass.spacer(context, 8))
                        card.addView(
                            LiquidGlass.pillButton(context, "添加到课表", accentBlue, primary = false) {
                                emitAddExamToTimetable(e)
                            },
                        )
                    }
                    holder.addView(card)
                }
            } else if (exams != null) {
                val empty = LiquidGlass.card(context)
                empty.addView(LiquidGlass.text(context, "暂无未开始的考试", 14f, LiquidGlass.textSecondary(context)))
                holder.addView(empty)
            }

            // 2. 已结束考试（默认自动收起，点击可展开）
            if (split.finished.isNotEmpty()) {
                val toggleCard = LiquidGlass.card(context, padV = 12, bottomMarginDp = 8)
                val tRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                tRow.addView(
                    LiquidGlass.text(
                        context,
                        "已结束考试（${split.finished.size} 场）",
                        14.5f,
                        LiquidGlass.textSecondary(context),
                        bold = true,
                    ),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                tRow.addView(
                    LiquidGlass.text(
                        context,
                        if (finishedExpanded) "收起 ▲" else "展开 ▼",
                        13f,
                        LiquidGlass.readableAccent(context, accentBlue),
                        bold = true,
                    ),
                )
                toggleCard.addView(tRow)
                LiquidGlass.attachSpringPress(toggleCard)
                toggleCard.setOnClickListener {
                    finishedExpanded = !finishedExpanded
                    render()
                }
                holder.addView(toggleCard)

                if (finishedExpanded) {
                    split.finished.forEach { e ->
                        val card = LiquidGlass.card(context, padV = 11, bottomMarginDp = 8)
                        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                        row.addView(
                            LiquidGlass.text(context, e.courseName, 14.5f, LiquidGlass.textSecondary(context), bold = true),
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                        )
                        row.addView(LiquidGlass.badge(context, "已结束", accentGreen))
                        card.addView(row)
                        card.addView(LiquidGlass.text(context, "${e.rawTime} · ${e.room}", 12.5f, LiquidGlass.textMuted(context)))
                        holder.addView(card)
                    }
                }
            }
        }

        render()
        if (cachedExams() == null && credentials().first.isNotBlank() && !autoTriggered) {
            autoTriggered = true
            syncExams()
        }
        root.addView(holder)
        return root
    }

    // ---------------------------------------------------------------- 页面 2：全校蹭课（真实字段解析）

    private fun buildRubScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val resultBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val blueFg = LiquidGlass.readableAccent(context, accentBlue)

        val searchCard = LiquidGlass.card(context, tintColor = accentBlue)
        searchCard.addView(LiquidGlass.text(context, "全校蹭课查询", 15f, blueFg, bold = true))
        searchCard.addView(LiquidGlass.spacer(context, 8))
        val kwInput = LiquidGlass.input(context, "输入课程名或关键词")
        val status = LiquidGlass.text(context, "", 12f, LiquidGlass.textSecondary(context))
        searchCard.addView(kwInput)
        searchCard.addView(LiquidGlass.spacer(context, 8))
        searchCard.addView(
            LiquidGlass.pillButton(context, "搜索课程", accentBlue) {
                val kw = kwInput.text.toString().trim()
                if (kw.isBlank()) {
                    Toast.makeText(context, "请输入搜索关键词", Toast.LENGTH_SHORT).show()
                    return@pillButton
                }
                status.text = "搜索中..."
                LiquidGlass.runAsync(
                    work = { HzauLionClient.searchRubCourses(kw) },
                    onSuccess = { arr ->
                        status.text = "共 ${arr.length()} 门"
                        resultBox.removeAllViews()
                        for (i in 0 until arr.length().coerceAtMost(35)) {
                            val item = arr.optJSONObject(i) ?: continue
                            val card = LiquidGlass.card(context, padV = 12, bottomMarginDp = 8)
                            val title = item.optString("cname").ifBlank { item.optString("name") }
                            val teacher = item.optString("tname").ifBlank { item.optString("teacher") }
                            val site = item.optString("siteName")
                            val time = listOf(item.optString("weekday"), item.optString("classTime"), item.optString("week"))
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                            row.addView(
                                LiquidGlass.text(context, title, 15f, bold = true),
                                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                            )
                            if (site.isNotBlank()) row.addView(LiquidGlass.badge(context, site, accentBlue))
                            card.addView(row)
                            card.addView(
                                LiquidGlass.text(
                                    context,
                                    listOf(teacher, time).filter { it.isNotBlank() }.joinToString(" · "),
                                    13f,
                                    LiquidGlass.textSecondary(context),
                                ).apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
                            )
                            val cls = item.optString("className")
                            if (cls.isNotBlank()) {
                                card.addView(LiquidGlass.text(context, cls, 12f, LiquidGlass.textMuted(context)))
                            }
                            resultBox.addView(card)
                        }
                    },
                    onError = { err -> status.text = "搜索失败：${err.message}" },
                )
            },
        )
        searchCard.addView(status.apply { setPadding(0, LiquidGlass.dp(context, 6), 0, 0) })

        root.addView(searchCard)
        root.addView(resultBox)
        return root
    }

    // ---------------------------------------------------------------- 主页直观组件：下一场未开始考试

    private fun buildExamWidget(context: Context): View {
        val exams = cachedExams()
        val next = exams?.let { HzauParsers.parseExamSchedule(it).upcoming.firstOrNull() }
        val fg = LiquidGlass.readableAccent(context, accentAmber)
        val sub = if (next != null) {
            when {
                next.daysUntil == null -> next.room
                next.daysUntil <= 0 -> "今天 · ${next.room}"
                else -> "${next.daysUntil} 天后 · ${next.room}"
            }
        } else ""
        return LiquidGlass.unifiedWidget(
            context = context,
            title = "下一场考试",
            value = next?.courseName ?: "暂无待考",
            subtitle = sub,
            accentColor = accentAmber,
            valueColor = fg,
        )
    }

    companion object {
        private const val KEY_CACHE_EXAMS = "cache_exams"
    }
}
