package com.openschedule.plugin.hzau.freeroom

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.openschedule.plugin.hzau.shared.HzauLionClient
import com.openschedule.plugin.hzau.shared.LiquidGlass
import com.openschedule.plugin.sdk.HostPlugin
import com.openschedule.plugin.sdk.NativeScreen
import com.openschedule.plugin.sdk.NativeWidget
import com.openschedule.plugin.sdk.PluginHost
import org.json.JSONArray
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 华农「空教室与自习导航」原生液态玻璃插件。
 * 高对比度矩阵单元格，直观区分壁纸背景；无冗余小字。
 */
class FreeRoomPlugin : HostPlugin {

    private var host: PluginHost? = null
    private val accentIndigo = Color.parseColor("#4F46E5")
    private val accentGreen = Color.parseColor("#16A34A")
    private val accentAmber = Color.parseColor("#D97706")
    private val accentRed = Color.parseColor("#DC2626")

    private val buildings = listOf("一教", "二教", "三教A", "三教B", "三教C", "四教A", "四教B", "四教C")
    private val floors = listOf(1, 2, 3, 4, 5)
    private val periods = listOf("1~2节", "3~4节", "5~6节", "7~8节", "9~11节")

    override fun onCreate(host: PluginHost) {
        this.host = host
    }

    override fun onDestroy() {
        host = null
    }

    override fun screens(): List<NativeScreen> = listOf(
        NativeScreen("freeroom", "空教室", "grid") { ctx -> buildScreen(ctx) },
    )

    override fun widgets(): List<NativeWidget> = listOf(
        NativeWidget("freeroom_quick", "空教室", "grid", columns = 1, rows = 1) { ctx ->
            buildWidget(ctx)
        },
    )

    private fun buildScreen(context: Context): View {
        val root = LiquidGlass.pageRoot(context)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        var buildIdx = buildings.indexOf(host?.getString(KEY_BUILDING, "三教A")).coerceAtLeast(0)
        var floorIdx = floors.indexOf(host?.getString(KEY_FLOOR, "1")?.toIntOrNull() ?: 1).coerceAtLeast(0)
        var dayOffset = 0
        var periodFilter = 0
        var matrix: JSONArray? = host?.getString(KEY_CACHE_MATRIX, null)?.let { runCatching { JSONArray(it) }.getOrNull() }
        var statusMsg = ""

        fun currentSite(): String = "${buildings[buildIdx]}${floors[floorIdx]}"
        fun currentDate(): String = LocalDate.now().plusDays(dayOffset.toLong()).format(DateTimeFormatter.ISO_LOCAL_DATE)

        lateinit var render: () -> Unit

        fun fetch() {
            val site = currentSite()
            val date = currentDate()
            statusMsg = "查询中..."
            render()
            LiquidGlass.runAsync(
                work = { HzauLionClient.getFreeRooms(site, date) },
                onSuccess = { arr ->
                    matrix = arr
                    host?.putString(KEY_BUILDING, buildings[buildIdx])
                    host?.putString(KEY_FLOOR, floors[floorIdx].toString())
                    host?.putString(KEY_CACHE_SITE, site)
                    LiquidGlass.safePut(host, KEY_CACHE_MATRIX, arr.toString())
                    statusMsg = if (arr.length() == 0) "今日 $site 暂无排课矩阵数据" else ""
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
            val indigoFg = LiquidGlass.readableAccent(context, accentIndigo)
            val greenFg = LiquidGlass.readableAccent(context, accentGreen)
            val dark = LiquidGlass.isDark(context)

            val ctrl = LiquidGlass.card(context, tintColor = accentIndigo)
            val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            head.addView(
                LiquidGlass.text(context, "${currentSite()} 空教室", 15.5f, indigoFg, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            head.addView(LiquidGlass.badge(context, currentDate().substring(5), accentIndigo))
            ctrl.addView(head)
            ctrl.addView(LiquidGlass.spacer(context, 8))

            ctrl.addView(
                LiquidGlass.chipRow(context, buildings, buildIdx, accentIndigo) { idx ->
                    buildIdx = idx
                    fetch()
                },
            )
            ctrl.addView(
                LiquidGlass.chipRow(context, floors.map { "${it}楼" }, floorIdx, accentIndigo) { idx ->
                    floorIdx = idx
                    fetch()
                },
            )
            ctrl.addView(
                LiquidGlass.chipRow(context, listOf("今天", "明天", "后天"), dayOffset, accentGreen) { idx ->
                    dayOffset = idx
                    fetch()
                },
            )
            ctrl.addView(
                LiquidGlass.chipRow(context, listOf("全部") + periods, periodFilter, accentGreen) { idx ->
                    periodFilter = idx
                    render()
                },
            )
            if (statusMsg.isNotBlank()) {
                ctrl.addView(
                    LiquidGlass.text(context, statusMsg, 12.5f, LiquidGlass.textSecondary(context))
                        .apply { setPadding(0, LiquidGlass.dp(context, 4), 0, 0) },
                )
            }
            ctrl.addView(LiquidGlass.spacer(context, 6))
            ctrl.addView(LiquidGlass.pillButton(context, "刷新 ${currentSite()}", accentIndigo) { fetch() })
            holder.addView(ctrl)

            val m = matrix
            if (m != null && m.length() > 0) {
                val floorNum = floors[floorIdx]
                val tableCard = LiquidGlass.card(context)
                val headerRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                headerRow.addView(
                    LiquidGlass.text(context, "教室", 12.5f, LiquidGlass.textSecondary(context), bold = true),
                    LinearLayout.LayoutParams(LiquidGlass.dp(context, 54), ViewGroup.LayoutParams.WRAP_CONTENT),
                )
                periods.forEach { p ->
                    headerRow.addView(
                        LiquidGlass.text(context, p.removeSuffix("节"), 12f, LiquidGlass.textSecondary(context), bold = true).apply {
                            gravity = Gravity.CENTER
                        },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                }
                tableCard.addView(headerRow)
                tableCard.addView(LiquidGlass.divider(context))

                var shownRows = 0
                for (i in 0 until m.length()) {
                    val rowArr = m.optJSONArray(i) ?: continue
                    if (periodFilter > 0 && rowArr.optInt(periodFilter - 1, 1) != 0) continue
                    val roomNo = floorNum * 100 + i + 1
                    val rView = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, LiquidGlass.dp(context, 5), 0, LiquidGlass.dp(context, 5))
                    }
                    rView.addView(
                        LiquidGlass.text(context, "$roomNo", 14f, bold = true),
                        LinearLayout.LayoutParams(LiquidGlass.dp(context, 54), ViewGroup.LayoutParams.WRAP_CONTENT),
                    )
                    for (col in 0 until 5) {
                        val state = rowArr.optInt(col, 1)
                        val isFree = state == 0
                        val (label, fgColor, bgColor, strokeColor) = when (state) {
                            0 -> listOf(
                                "空",
                                greenFg,
                                if (dark) Color.parseColor("#3816A34A") else Color.parseColor("#2816A34A"),
                                greenFg,
                            )
                            2 -> listOf(
                                "借",
                                LiquidGlass.readableAccent(context, accentAmber),
                                if (dark) Color.parseColor("#33D97706") else Color.parseColor("#22D97706"),
                                Color.TRANSPARENT,
                            )
                            3 -> listOf(
                                "考",
                                LiquidGlass.readableAccent(context, accentRed),
                                if (dark) Color.parseColor("#33DC2626") else Color.parseColor("#22DC2626"),
                                Color.TRANSPARENT,
                            )
                            else -> listOf(
                                "课",
                                LiquidGlass.textMuted(context),
                                if (dark) Color.parseColor("#33FFFFFF") else Color.parseColor("#1A0F172A"),
                                Color.TRANSPARENT,
                            )
                        }
                        val cell = LiquidGlass.text(
                            context,
                            label as String,
                            12.5f,
                            fgColor as Int,
                            bold = isFree,
                        ).apply {
                            gravity = Gravity.CENTER
                            background = GradientDrawable().apply {
                                cornerRadius = LiquidGlass.dpF(context, 8f)
                                setColor(bgColor as Int)
                                val sc = strokeColor as Int
                                if (sc != Color.TRANSPARENT) {
                                    setStroke(LiquidGlass.dp(context, 1).coerceAtLeast(1), sc)
                                }
                            }
                            setPadding(0, LiquidGlass.dp(context, 6), 0, LiquidGlass.dp(context, 6))
                        }
                        rView.addView(
                            cell,
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                marginStart = LiquidGlass.dp(context, 4)
                            },
                        )
                    }
                    tableCard.addView(rView)
                    shownRows++
                }
                if (shownRows == 0) {
                    tableCard.addView(LiquidGlass.text(context, "该时段暂无空闲教室", 13.5f, LiquidGlass.textSecondary(context)))
                }
                holder.addView(tableCard)
            }
        }

        render()
        fetch()
        root.addView(holder)
        return root
    }

    private fun buildWidget(context: Context): View {
        val site = host?.getString(KEY_CACHE_SITE, "三教A1").orEmpty()
        val m = host?.getString(KEY_CACHE_MATRIX, null)?.let { runCatching { JSONArray(it) }.getOrNull() }
        var freeSlots = 0
        if (m != null) {
            for (i in 0 until m.length()) {
                val r = m.optJSONArray(i) ?: continue
                for (c in 0 until r.length()) if (r.optInt(c, 1) == 0) freeSlots++
            }
        }
        val has = m != null && m.length() > 0
        return LiquidGlass.unifiedWidget(
            context = context,
            title = "空教室",
            value = if (has) "${m!!.length()} 间" else "查空教室",
            subtitle = if (has) "$site · $freeSlots 节空闲" else site,
            accentColor = accentIndigo,
            valueColor = LiquidGlass.readableAccent(context, accentIndigo),
        )
    }

    companion object {
        private const val KEY_BUILDING = "fav_building"
        private const val KEY_FLOOR = "fav_floor"
        private const val KEY_CACHE_SITE = "cache_site"
        private const val KEY_CACHE_MATRIX = "cache_matrix"
    }
}
