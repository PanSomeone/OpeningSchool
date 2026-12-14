package com.openschedule.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.openschedule.R
import com.openschedule.app.MainActivity
import com.openschedule.core.data.TimetableStore
import com.openschedule.core.model.Course
import com.openschedule.core.model.CourseSlot
import com.openschedule.core.model.Timetable
import com.openschedule.core.model.WeekMath
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

data class WidgetCourseItem(
    val name: String,
    val periodRange: String,
    val timeRange: String,
    val location: String,
    val teacher: String,
)

data class CampusLiveSummary(
    val dormLabel: String = "电费",
    val powerText: String = "--",
    val netBalanceText: String = "--",
    val chargerLabel: String = "充电桩",
    val chargerFreeText: String = "--",
    val runCountText: String = "--",
    val nextExamText: String = "--",
)

data class WidgetSnapshot(
    val weekLabel: String,
    val dateLabel: String,
    val todayTitle: String,
    val tomorrowTitle: String,
    val nextCourse: WidgetCourseItem?,
    val todayRemaining: List<WidgetCourseItem>,
    val todayAll: List<WidgetCourseItem>,
    val tomorrowAll: List<WidgetCourseItem>,
    val campus: CampusLiveSummary,
)

object WidgetDataHelper {

    const val ACTION_REFRESH_ALL = "com.openschedule.widget.ACTION_REFRESH_ALL"

    fun loadSnapshot(context: Context): WidgetSnapshot {
        val timetable = TimetableStore(context).active
        val today = LocalDate.now()
        val now = LocalTime.now()
        val week = WeekMath.currentWeek(
            today = today,
            semesterStart = WeekMath.parseDate(timetable.semesterStart),
            totalWeeks = timetable.totalWeeks,
        )
        val todayItems = coursesForDate(timetable, today, week)
        val tomorrow = today.plusDays(1)
        val tomorrowWeek = WeekMath.currentWeek(
            today = tomorrow,
            semesterStart = WeekMath.parseDate(timetable.semesterStart),
            totalWeeks = timetable.totalWeeks,
        )
        val tomorrowItems = coursesForDate(timetable, tomorrow, tomorrowWeek)

        val remaining = todayItems.filter { (_, slot) ->
            val endStr = timetable.period(slot.endPeriod)?.end
            val endTime = runCatching { LocalTime.parse(endStr) }.getOrNull()
            endTime == null || !endTime.isBefore(now)
        }.map { (c, s) -> toWidgetCourse(timetable, c, s) }

        val todayAll = todayItems.map { (c, s) -> toWidgetCourse(timetable, c, s) }
        val tomorrowAll = tomorrowItems.map { (c, s) -> toWidgetCourse(timetable, c, s) }

        val fmt = DateTimeFormatter.ofPattern("M/d")
        val weekLabel = "第${week}周 · ${WeekMath.dayLabel(today.dayOfWeek.value)}"
        val dateLabel = today.format(fmt)
        return WidgetSnapshot(
            weekLabel = weekLabel,
            dateLabel = dateLabel,
            todayTitle = "今天 (${today.format(fmt)})",
            tomorrowTitle = "明天 (${tomorrow.format(fmt)})",
            nextCourse = remaining.firstOrNull(),
            todayRemaining = remaining,
            todayAll = todayAll,
            tomorrowAll = tomorrowAll,
            campus = readCampusSummary(context),
        )
    }

    private fun coursesForDate(
        timetable: Timetable,
        date: LocalDate,
        week: Int,
    ): List<Pair<Course, CourseSlot>> = timetable.courses
        .flatMap { c -> c.slotsOn(date.dayOfWeek.value, week).map { s -> c to s } }
        .sortedBy { it.second.startPeriod }

    private fun toWidgetCourse(timetable: Timetable, c: Course, s: CourseSlot): WidgetCourseItem {
        val start = timetable.period(s.startPeriod)?.start.orEmpty()
        val end = timetable.period(s.endPeriod)?.end.orEmpty()
        val timeRange = if (start.isNotBlank() && end.isNotBlank()) "$start-$end" else "第${s.startPeriod}-${s.endPeriod}节"
        val periodRange = if (s.startPeriod == s.endPeriod) "${s.startPeriod}节" else "${s.startPeriod}-${s.endPeriod}节"
        val loc = c.location.trim().replaceFirst(Regex("^本部[\\s·-]+"), "")
        return WidgetCourseItem(
            name = c.name,
            periodRange = periodRange,
            timeRange = timeRange,
            location = loc.ifBlank { "地点待定" },
            teacher = c.teacher,
        )
    }

    private fun readPluginMap(context: Context, pluginId: String): Map<String, String> {
        val file = File(context.filesDir, "native-plugin-data/$pluginId.json")
        if (!file.isFile) return emptyMap()
        return runCatching {
            val obj = JSONObject(file.readText())
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    put(k, obj.optString(k))
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun readCampusSummary(context: Context): CampusLiveSummary {
        val util = readPluginMap(context, "hzau.utilities")
        val mob = readPluginMap(context, "hzau.mobility")
        val health = readPluginMap(context, "hzau.health")
        val exams = readPluginMap(context, "hzau.exams")

        val roomLabel = util["room_label"].orEmpty().ifBlank { "电费余额" }
        val powerVal = util["cache_power"]?.let {
            runCatching { JSONObject(it).optDouble("value", -1.0) }.getOrNull()
        } ?: -1.0
        val powerText = if (powerVal >= 0) "¥${"%.2f".format(powerVal)}" else "--"

        val netBal = util["cache_net_balance"].orEmpty()
        val netText = if (netBal.isNotBlank()) "¥$netBal" else "--"

        val favSummary = mob["fav_charger_summary"]?.let { raw ->
            runCatching { JSONObject(raw) }.getOrNull()
        }
        val favCount = favSummary?.optInt("count", 0) ?: 0
        val (chargerLabel, chargerText) = if (favCount > 0) {
            val lbl = favSummary?.optString("label").orEmpty().ifBlank { "关注${favCount}桩" }
            val free = favSummary?.optInt("free_ports", -1) ?: -1
            lbl to if (free >= 0) "${free}空" else "--"
        } else {
            val area = mob["charger_area"].orEmpty().ifBlank { "充电桩" }
            val freePorts = mob["cache_charger"]?.let {
                runCatching { JSONObject(it).optInt("free_ports", -1) }.getOrNull()
            } ?: -1
            (if (area == "全部") "全校桩" else "${area}桩") to (if (freePorts >= 0) "${freePorts}空" else "--")
        }

        val runNum = health["cache_southlake"]?.let { raw ->
            runCatching {
                val arr = JSONObject(raw).optJSONArray("items")
                val numStr = arr?.optJSONObject(0)?.optString("num").orEmpty().trim()
                val d = numStr.toDoubleOrNull()
                when {
                    d == null -> numStr
                    d % 1.0 == 0.0 -> "${d.toInt()}次"
                    else -> "${"%.1f".format(d)}次"
                }
            }.getOrNull()
        }.orEmpty().ifBlank { "--" }

        val nextExam = exams["cache_exams"]?.let { raw ->
            runCatching { findNextExamText(JSONArray(raw)) }.getOrNull()
        }.orEmpty().ifBlank { "--" }

        return CampusLiveSummary(
            dormLabel = roomLabel,
            powerText = powerText,
            netBalanceText = netText,
            chargerLabel = chargerLabel,
            chargerFreeText = chargerText,
            runCountText = runNum,
            nextExamText = nextExam,
        )
    }

    private fun findNextExamText(arr: JSONArray): String {
        val now = LocalDateTime.now()
        val re = Regex("(\\d{4}-\\d{2}-\\d{2})\\s*\\((\\d{2}:\\d{2})-(\\d{2}:\\d{2})\\)")
        var bestName = ""
        var bestDays = Long.MAX_VALUE
        var bestTime = LocalDateTime.MAX
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val m = re.find(o.optString("kssj")) ?: continue
            val dtStart = runCatching { LocalDateTime.of(LocalDate.parse(m.groupValues[1]), LocalTime.parse(m.groupValues[2])) }.getOrNull() ?: continue
            val dtEnd = runCatching { LocalDateTime.of(LocalDate.parse(m.groupValues[1]), LocalTime.parse(m.groupValues[3])) }.getOrNull() ?: dtStart
            if (dtEnd.isBefore(now)) continue
            if (dtStart.isBefore(bestTime)) {
                bestTime = dtStart
                bestName = o.optString("kcmc")
                bestDays = ChronoUnit.DAYS.between(now.toLocalDate(), dtStart.toLocalDate())
            }
        }
        return if (bestName.isBlank()) "" else if (bestDays <= 0) "今 $bestName" else "${bestDays}天 $bestName"
    }

    fun launchAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun refreshBroadcastIntent(context: Context): PendingIntent {
        val intent = Intent(context, SplitDashboardWidgetProvider::class.java).apply {
            action = ACTION_REFRESH_ALL
        }
        return PendingIntent.getBroadcast(
            context,
            101,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

object WidgetUpdater {
    private val providers = listOf(
        NextCourseWidgetProvider::class.java,
        CompactTodayWidgetProvider::class.java,
        TwoDayScheduleWidgetProvider::class.java,
        FullDay4x2WidgetProvider::class.java,
        SplitDashboardWidgetProvider::class.java,
        DailyListWidgetProvider::class.java,
        CampusLiveWidgetProvider::class.java,
    )

    private fun safeSnapshot(context: Context): WidgetSnapshot =
        runCatching { WidgetDataHelper.loadSnapshot(context.applicationContext) }.getOrElse {
            val today = LocalDate.now()
            val fmt = DateTimeFormatter.ofPattern("M/d")
            WidgetSnapshot(
                weekLabel = WeekMath.dayLabel(today.dayOfWeek.value),
                dateLabel = today.format(fmt),
                todayTitle = "今天 (${today.format(fmt)})",
                tomorrowTitle = "明天 (${today.plusDays(1).format(fmt)})",
                nextCourse = null,
                todayRemaining = emptyList(),
                todayAll = emptyList(),
                tomorrowAll = emptyList(),
                campus = CampusLiveSummary(),
            )
        }

    fun updateProvider(
        context: Context,
        mgr: AppWidgetManager,
        cls: Class<*>,
        appWidgetIds: IntArray,
    ) {
        if (appWidgetIds.isEmpty()) return
        val appContext = context.applicationContext
        val snapshot = safeSnapshot(appContext)
        appWidgetIds.forEach { id ->
            runCatching {
                val views = renderForClass(appContext, cls, snapshot)
                if (views != null) mgr.updateAppWidget(id, views)
            }
        }
    }

    fun refreshAll(context: Context) {
        val appContext = context.applicationContext
        val mgr = AppWidgetManager.getInstance(appContext)
        val snapshot = safeSnapshot(appContext)
        providers.forEach { cls ->
            val ids = runCatching { mgr.getAppWidgetIds(ComponentName(appContext, cls)) }.getOrNull() ?: return@forEach
            if (ids.isEmpty()) return@forEach
            ids.forEach { id ->
                runCatching {
                    val views = renderForClass(appContext, cls, snapshot)
                    if (views != null) mgr.updateAppWidget(id, views)
                }
            }
        }
    }

    private fun renderForClass(context: Context, cls: Class<*>, snapshot: WidgetSnapshot): RemoteViews? =
        when (cls) {
            NextCourseWidgetProvider::class.java -> renderNextCourse(context, snapshot)
            CompactTodayWidgetProvider::class.java -> renderCompactToday(context, snapshot)
            TwoDayScheduleWidgetProvider::class.java -> renderTwoDay(context, snapshot)
            FullDay4x2WidgetProvider::class.java -> renderFullDay4x2(context, snapshot)
            SplitDashboardWidgetProvider::class.java -> renderSplitDashboard(context, snapshot)
            DailyListWidgetProvider::class.java -> renderDailyList(context, snapshot)
            CampusLiveWidgetProvider::class.java -> renderCampusLive(context, snapshot)
            else -> null
        }

    fun renderNextCourse(context: Context, s: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_next_course).apply {
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context))
            setTextViewText(R.id.widget_week, s.weekLabel)
            val next = s.nextCourse
            if (next != null) {
                setTextViewText(R.id.widget_title, next.name)
                setTextViewText(R.id.widget_subtitle, "${next.timeRange} · ${next.location}")
            } else {
                setTextViewText(R.id.widget_title, if (s.todayAll.isEmpty()) "今日无课" else "今日课程已结束")
                setTextViewText(R.id.widget_subtitle, "点击打开课表")
            }
        }

    fun renderCompactToday(context: Context, s: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_compact_today).apply {
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context))
            setTextViewText(R.id.widget_header, "${s.weekLabel} · 剩余${s.todayRemaining.size}节")
            val rowIds = listOf(R.id.row_1, R.id.row_2, R.id.row_3)
            val titleIds = listOf(R.id.row_1_title, R.id.row_2_title, R.id.row_3_title)
            val subIds = listOf(R.id.row_1_sub, R.id.row_2_sub, R.id.row_3_sub)
            val list = s.todayRemaining.ifEmpty { s.todayAll }
            if (list.isEmpty()) {
                setViewVisibility(R.id.widget_empty, View.VISIBLE)
                rowIds.forEach { setViewVisibility(it, View.GONE) }
            } else {
                setViewVisibility(R.id.widget_empty, View.GONE)
                for (i in 0 until 3) {
                    val item = list.getOrNull(i)
                    if (item == null) {
                        setViewVisibility(rowIds[i], View.GONE)
                    } else {
                        setViewVisibility(rowIds[i], View.VISIBLE)
                        setTextViewText(titleIds[i], item.name)
                        setTextViewText(subIds[i], "${item.timeRange} ${item.location}")
                    }
                }
            }
        }

    fun renderTwoDay(context: Context, s: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_two_day).apply {
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context))
            setTextViewText(R.id.col_today_title, s.todayTitle)
            setTextViewText(R.id.col_tomorrow_title, s.tomorrowTitle)
            setTextViewText(R.id.col_today_body, formatLines(s.todayRemaining.ifEmpty { s.todayAll }, "今日无课"))
            setTextViewText(R.id.col_tomorrow_body, formatLines(s.tomorrowAll, "明日无课"))
        }

    fun renderSplitDashboard(context: Context, s: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_split_dashboard).apply {
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context))
            setOnClickPendingIntent(R.id.btn_refresh, WidgetDataHelper.refreshBroadcastIntent(context))
            setTextViewText(R.id.left_header, s.weekLabel)
            val leftList = s.todayRemaining.ifEmpty { s.todayAll }
            val tIds = listOf(R.id.left_c1, R.id.left_c2, R.id.left_c3)
            val sIds = listOf(R.id.left_s1, R.id.left_s2, R.id.left_s3)
            if (leftList.isEmpty()) {
                setTextViewText(R.id.left_c1, "今日无课")
                setTextViewText(R.id.left_s1, if (s.tomorrowAll.isNotEmpty()) "明有 ${s.tomorrowAll.size} 节课" else "好好休息")
                setViewVisibility(R.id.left_c2, View.GONE)
                setViewVisibility(R.id.left_s2, View.GONE)
                setViewVisibility(R.id.left_c3, View.GONE)
                setViewVisibility(R.id.left_s3, View.GONE)
            } else {
                for (i in 0 until 3) {
                    val item = leftList.getOrNull(i)
                    if (item == null) {
                        setViewVisibility(tIds[i], View.GONE)
                        setViewVisibility(sIds[i], View.GONE)
                    } else {
                        setViewVisibility(tIds[i], View.VISIBLE)
                        setViewVisibility(sIds[i], View.VISIBLE)
                        setTextViewText(tIds[i], item.name)
                        setTextViewText(sIds[i], "${item.timeRange} · ${item.location}")
                    }
                }
            }
            // 右侧校园实时模块（直观大数字）
            setTextViewText(R.id.tile_power_label, s.campus.dormLabel)
            setTextViewText(R.id.tile_power_val, s.campus.powerText)
            setTextViewText(R.id.tile_net_label, "网费")
            setTextViewText(R.id.tile_net_val, s.campus.netBalanceText)
            setTextViewText(R.id.tile_charger_label, s.campus.chargerLabel)
            setTextViewText(R.id.tile_charger_val, s.campus.chargerFreeText)
            setTextViewText(R.id.tile_run_label, "南湖跑")
            setTextViewText(R.id.tile_run_val, s.campus.runCountText)
        }

    fun renderDailyList(context: Context, s: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_daily_list).apply {
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context))
            setTextViewText(R.id.daily_header, "${s.todayTitle} · ${s.weekLabel}")
            val rows = listOf(R.id.d_row_1, R.id.d_row_2, R.id.d_row_3, R.id.d_row_4, R.id.d_row_5, R.id.d_row_6)
            val titles = listOf(R.id.d_t_1, R.id.d_t_2, R.id.d_t_3, R.id.d_t_4, R.id.d_t_5, R.id.d_t_6)
            val subs = listOf(R.id.d_s_1, R.id.d_s_2, R.id.d_s_3, R.id.d_s_4, R.id.d_s_5, R.id.d_s_6)
            if (s.todayAll.isEmpty()) {
                setViewVisibility(R.id.daily_empty, View.VISIBLE)
                rows.forEach { setViewVisibility(it, View.GONE) }
            } else {
                setViewVisibility(R.id.daily_empty, View.GONE)
                for (i in 0 until 6) {
                    val item = s.todayAll.getOrNull(i)
                    if (item == null) {
                        setViewVisibility(rows[i], View.GONE)
                    } else {
                        setViewVisibility(rows[i], View.VISIBLE)
                        setTextViewText(titles[i], "${item.periodRange} · ${item.name}")
                        setTextViewText(subs[i], "${item.timeRange} · ${item.location}")
                    }
                }
            }
        }

    fun renderFullDay4x2(context: Context, s: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_full_day_4x2).apply {
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context))
            setOnClickPendingIntent(R.id.full4x2_refresh, WidgetDataHelper.refreshBroadcastIntent(context))
            setTextViewText(R.id.full4x2_header, "${s.todayTitle} · ${s.weekLabel}")
            val list = s.todayAll
            setTextViewText(
                R.id.full4x2_count,
                if (list.isEmpty()) "0 节" else "共 ${list.size} 节",
            )
            val rows = listOf(R.id.f42_row_1, R.id.f42_row_2, R.id.f42_row_3)
            val items = listOf(
                R.id.f42_item_1,
                R.id.f42_item_2,
                R.id.f42_item_3,
                R.id.f42_item_4,
                R.id.f42_item_5,
                R.id.f42_item_6,
            )
            val titles = listOf(
                R.id.f42_title_1,
                R.id.f42_title_2,
                R.id.f42_title_3,
                R.id.f42_title_4,
                R.id.f42_title_5,
                R.id.f42_title_6,
            )
            val metas = listOf(
                R.id.f42_meta_1,
                R.id.f42_meta_2,
                R.id.f42_meta_3,
                R.id.f42_meta_4,
                R.id.f42_meta_5,
                R.id.f42_meta_6,
            )
            if (list.isEmpty()) {
                setViewVisibility(R.id.full4x2_empty, View.VISIBLE)
                rows.forEach { setViewVisibility(it, View.GONE) }
            } else {
                setViewVisibility(R.id.full4x2_empty, View.GONE)
                for (rIdx in rows.indices) {
                    val left = list.getOrNull(rIdx * 2)
                    val right = list.getOrNull(rIdx * 2 + 1)
                    if (left == null && right == null) {
                        setViewVisibility(rows[rIdx], View.GONE)
                    } else {
                        setViewVisibility(rows[rIdx], View.VISIBLE)
                        for (cIdx in 0..1) {
                            val idx = rIdx * 2 + cIdx
                            val c = list.getOrNull(idx)
                            if (c == null) {
                                setViewVisibility(items[idx], View.INVISIBLE)
                            } else {
                                setViewVisibility(items[idx], View.VISIBLE)
                                setTextViewText(titles[idx], "${c.periodRange} · ${c.name}")
                                setTextViewText(metas[idx], "${c.timeRange} · ${c.location}")
                            }
                        }
                    }
                }
            }
        }

    fun renderCampusLive(context: Context, s: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_campus_live).apply {
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context))
            setTextViewText(R.id.live_header, "校园实时 · ${s.dateLabel}")
            setTextViewText(R.id.c_power_label, s.campus.dormLabel)
            setTextViewText(R.id.c_power_val, s.campus.powerText)
            setTextViewText(R.id.c_net_label, "网费")
            setTextViewText(R.id.c_net_val, s.campus.netBalanceText)
            setTextViewText(R.id.c_charger_label, s.campus.chargerLabel)
            setTextViewText(R.id.c_charger_val, s.campus.chargerFreeText)
            setTextViewText(R.id.c_run_label, if (s.campus.nextExamText != "--") "待考" else "南湖跑")
            setTextViewText(R.id.c_run_val, if (s.campus.nextExamText != "--") s.campus.nextExamText else s.campus.runCountText)
        }

    private fun formatLines(list: List<WidgetCourseItem>, emptyText: String): String {
        if (list.isEmpty()) return emptyText
        return list.take(4).joinToString("\n") { "${it.timeRange} ${it.name}" }
    }
}

abstract class BaseScheduleWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetUpdater.updateProvider(context, appWidgetManager, this::class.java, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle?,
    ) {
        WidgetUpdater.updateProvider(context, appWidgetManager, this::class.java, intArrayOf(appWidgetId))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == WidgetDataHelper.ACTION_REFRESH_ALL) {
            WidgetUpdater.refreshAll(context)
        }
    }
}

class NextCourseWidgetProvider : BaseScheduleWidgetProvider()
class CompactTodayWidgetProvider : BaseScheduleWidgetProvider()
class TwoDayScheduleWidgetProvider : BaseScheduleWidgetProvider()
class FullDay4x2WidgetProvider : BaseScheduleWidgetProvider()
class SplitDashboardWidgetProvider : BaseScheduleWidgetProvider()
class DailyListWidgetProvider : BaseScheduleWidgetProvider()
class CampusLiveWidgetProvider : BaseScheduleWidgetProvider()
