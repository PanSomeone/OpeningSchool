package com.openschedule.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.openschedule.R
import com.openschedule.app.MainActivity
import com.openschedule.core.data.TimetableStore
import com.openschedule.core.model.Course
import com.openschedule.core.model.CourseSlot
import com.openschedule.core.model.Timetable
import com.openschedule.core.model.TimetableOverlapLayout
import com.openschedule.core.model.WeekMath
import com.openschedule.core.model.normalizedColor
import com.openschedule.plugin.hotwater.HotWaterWidgetBridge
import com.openschedule.plugin.hotwater.HotWaterWidgetSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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
    val startTime: String,
    val endTime: String,
    val timeRange: String,
    val location: String,
    val teacher: String,
    val accentColor: Int,
    val isExam: Boolean,
    val isOngoing: Boolean,
    val isFinished: Boolean,
)

data class NextExamWidgetInfo(
    val name: String,
    val daysUntil: Long,
    val timeText: String,
    val roomText: String,
)

data class CampusLiveSummary(
    val dormLabel: String = "电费",
    val powerText: String = "--",
    val netBalanceText: String = "--",
    val chargerLabel: String = "充电桩",
    val chargerFreeText: String = "--",
    val runCountText: String = "--",
    val nextExamText: String = "--",
    val nextExam: NextExamWidgetInfo? = null,
    val hotWater: HotWaterWidgetSnapshot = HotWaterWidgetSnapshot(
        signedIn = false,
        accountName = "",
        deviceId = "",
        deviceName = "",
        deviceCount = 0,
        isRunning = false,
    ),
)

data class WidgetSnapshot(
    val currentWeek: Int,
    val weekPill: String,
    val weekLabel: String,
    val dateHeader: String,
    val dateLabel: String,
    val todayTitle: String,
    val tomorrowTitle: String,
    val nextCourse: WidgetCourseItem?,
    val nextIsTomorrow: Boolean,
    val todayRemaining: List<WidgetCourseItem>,
    val todayAll: List<WidgetCourseItem>,
    val tomorrowAll: List<WidgetCourseItem>,
    val timetable: Timetable,
    val today: LocalDate,
    val campus: CampusLiveSummary,
)

object WidgetDataHelper {

    const val ACTION_REFRESH_ALL = "com.openschedule.widget.ACTION_REFRESH_ALL"
    const val ACTION_HOTWATER_TOGGLE = "com.openschedule.widget.ACTION_HOTWATER_TOGGLE"
    const val ACTION_HOTWATER_REFRESH = "com.openschedule.widget.ACTION_HOTWATER_REFRESH"

    internal val COURSE_ACCENT_BARS = intArrayOf(
        0xFF2563EB.toInt(), // blue
        0xFF16A34A.toInt(), // green
        0xFFEA580C.toInt(), // orange
        0xFFDB2777.toInt(), // pink
        0xFF7C3AED.toInt(), // purple
        0xFF0D9488.toInt(), // teal
        0xFF65A30D.toInt(), // olive
        0xFFE11D48.toInt(), // coral
        0xFF475569.toInt(), // slate
        0xFF9333EA.toInt(), // violet
        0xFF4F46E5.toInt(), // indigo
        0xFF15803D.toInt(), // lime
        0xFFD97706.toInt(), // amber
        0xFFDC2626.toInt(), // rose / exam crimson
        0xFF0284C7.toInt(), // sky
        0xFF059669.toInt(), // mint
        0xFF6D28D9.toInt(), // lavender
        0xFFC2410C.toInt(), // peach
        0xFF4D7C0F.toInt(), // sage
        0xFFC026D3.toInt(), // magenta
    )

    internal val COURSE_CARD_FILLS = intArrayOf(
        0xFFDCE7FF.toInt(),
        0xFFD8F5E5.toInt(),
        0xFFFFE6CC.toInt(),
        0xFFFBDDE8.toInt(),
        0xFFE7DFFF.toInt(),
        0xFFD9F2F5.toInt(),
        0xFFECEFCF.toInt(),
        0xFFFFE3D9.toInt(),
        0xFFE4E7EC.toInt(),
        0xFFF1E2FF.toInt(),
        0xFFDDE9FF.toInt(),
        0xFFE2F5D7.toInt(),
        0xFFFFF2CC.toInt(),
        0xFFFFD6DC.toInt(),
        0xFFD6F0FF.toInt(),
        0xFFD9F5EC.toInt(),
        0xFFE8E1FF.toInt(),
        0xFFFFE7D6.toInt(),
        0xFFE3EBDD.toInt(),
        0xFFF8DDF5.toInt(),
    )

    internal val COURSE_CARD_TEXTS = intArrayOf(
        0xFF14306B.toInt(),
        0xFF0C4A31.toInt(),
        0xFF6B3A00.toInt(),
        0xFF6B2143.toInt(),
        0xFF3A2670.toInt(),
        0xFF0E4A52.toInt(),
        0xFF444A0F.toInt(),
        0xFF662414.toInt(),
        0xFF2A2F37.toInt(),
        0xFF4B2A66.toInt(),
        0xFF123A66.toInt(),
        0xFF214A16.toInt(),
        0xFF5C4300.toInt(),
        0xFF881326.toInt(),
        0xFF0D3D56.toInt(),
        0xFF0A463A.toInt(),
        0xFF34245E.toInt(),
        0xFF663616.toInt(),
        0xFF33432A.toInt(),
        0xFF5E1C58.toInt(),
    )

    fun loadSnapshot(context: Context): WidgetSnapshot {
        val timetable = TimetableStore(context).active
        val today = LocalDate.now()
        val now = LocalTime.now()
        val week = WeekMath.currentWeek(
            today = today,
            semesterStart = WeekMath.parseDate(timetable.semesterStart),
            totalWeeks = timetable.totalWeeks,
        )
        val todayPairs = coursesForDate(timetable, today, week)
        val tomorrow = today.plusDays(1)
        val tomorrowWeek = WeekMath.currentWeek(
            today = tomorrow,
            semesterStart = WeekMath.parseDate(timetable.semesterStart),
            totalWeeks = timetable.totalWeeks,
        )
        val tomorrowPairs = coursesForDate(timetable, tomorrow, tomorrowWeek)

        val todayAll = todayPairs.map { (c, s) -> toWidgetCourse(timetable, c, s, now, isToday = true) }
        val todayRemaining = todayAll.filter { !it.isFinished }
        val tomorrowAll = tomorrowPairs.map { (c, s) -> toWidgetCourse(timetable, c, s, now, isToday = false) }

        val nextIsTomorrow = todayRemaining.isEmpty() && tomorrowAll.isNotEmpty()
        val nextCourse = todayRemaining.firstOrNull() ?: tomorrowAll.firstOrNull()

        val fmt = DateTimeFormatter.ofPattern("M/d")
        val cnFmt = DateTimeFormatter.ofPattern("M月d日")
        val dayLbl = WeekMath.dayLabel(today.dayOfWeek.value)
        return WidgetSnapshot(
            currentWeek = week,
            weekPill = "第${week}周",
            weekLabel = "第${week}周 · $dayLbl",
            dateHeader = "${today.format(cnFmt)} $dayLbl",
            dateLabel = today.format(fmt),
            todayTitle = "今日 ${today.format(fmt)}",
            tomorrowTitle = "明日 ${tomorrow.format(fmt)}",
            nextCourse = nextCourse,
            nextIsTomorrow = nextIsTomorrow,
            todayRemaining = todayRemaining,
            todayAll = todayAll,
            tomorrowAll = tomorrowAll,
            timetable = timetable,
            today = today,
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

    private fun toWidgetCourse(
        timetable: Timetable,
        c: Course,
        s: CourseSlot,
        now: LocalTime,
        isToday: Boolean,
    ): WidgetCourseItem {
        val start = timetable.period(s.startPeriod)?.start.orEmpty()
        val end = timetable.period(s.endPeriod)?.end.orEmpty()
        val startT = runCatching { LocalTime.parse(start) }.getOrNull()
        val endT = runCatching { LocalTime.parse(end) }.getOrNull()
        val finished = isToday && endT != null && endT.isBefore(now)
        val ongoing = isToday && startT != null && endT != null && !now.isBefore(startT) && !now.isAfter(endT)
        val timeRange = if (start.isNotBlank() && end.isNotBlank()) "$start-$end" else "第${s.startPeriod}-${s.endPeriod}节"
        val periodRange = if (s.startPeriod == s.endPeriod) "${s.startPeriod}节" else "${s.startPeriod}-${s.endPeriod}节"
        val loc = c.location.trim().replaceFirst(Regex("^本部[\\s·-]+"), "")
        val isExam = c.name.startsWith("【考试】") || c.name.startsWith("[考试]")
        val accent = if (isExam) {
            0xFFDC2626.toInt()
        } else {
            c.customColor?.toInt() ?: COURSE_ACCENT_BARS[normalizedColor(c.color)]
        }
        return WidgetCourseItem(
            name = c.name,
            periodRange = periodRange,
            startTime = start.ifBlank { "${s.startPeriod}节" },
            endTime = end.ifBlank { "${s.endPeriod}节" },
            timeRange = timeRange,
            location = loc.ifBlank { "地点待定" },
            teacher = c.teacher.trim(),
            accentColor = accent,
            isExam = isExam,
            isOngoing = ongoing,
            isFinished = finished,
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

        val nextExamInfo = exams["cache_exams"]?.let { raw ->
            runCatching { findNextExamInfo(JSONArray(raw)) }.getOrNull()
        }
        val nextExam = nextExamInfo?.let {
            if (it.daysUntil <= 0L) "今 ${it.name}" else "${it.daysUntil}天 ${it.name}"
        }.orEmpty().ifBlank { "--" }

        return CampusLiveSummary(
            dormLabel = roomLabel,
            powerText = powerText,
            netBalanceText = netText,
            chargerLabel = chargerLabel,
            chargerFreeText = chargerText,
            runCountText = runNum,
            nextExamText = nextExam,
            nextExam = nextExamInfo,
            hotWater = HotWaterWidgetBridge.readSnapshot(context),
        )
    }

    private fun findNextExamInfo(arr: JSONArray): NextExamWidgetInfo? {
        val now = LocalDateTime.now()
        val re = Regex("(\\d{4}-\\d{2}-\\d{2})\\s*\\((\\d{2}:\\d{2})-(\\d{2}:\\d{2})\\)")
        var best: NextExamWidgetInfo? = null
        var bestTime = LocalDateTime.MAX
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val m = re.find(o.optString("kssj")) ?: continue
            val dateStr = m.groupValues[1]
            val startStr = m.groupValues[2]
            val endStr = m.groupValues[3]
            val dtStart = runCatching { LocalDateTime.of(LocalDate.parse(dateStr), LocalTime.parse(startStr)) }.getOrNull() ?: continue
            val dtEnd = runCatching { LocalDateTime.of(LocalDate.parse(dateStr), LocalTime.parse(endStr)) }.getOrNull() ?: dtStart
            if (dtEnd.isBefore(now)) continue
            if (dtStart.isBefore(bestTime)) {
                bestTime = dtStart
                val name = o.optString("kcmc").trim()
                val room = o.optString("cdmc").trim()
                val seat = o.optString("zwh").trim()
                val roomText = listOf(room, if (seat.isNotBlank()) "座$seat" else "")
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                best = NextExamWidgetInfo(
                    name = name,
                    daysUntil = ChronoUnit.DAYS.between(now.toLocalDate(), dtStart.toLocalDate()),
                    timeText = "${dtStart.monthValue}/${dtStart.dayOfMonth} $startStr-$endStr",
                    roomText = roomText,
                )
            }
        }
        return best
    }

    fun launchAppIntent(context: Context, tab: String = "home", requestCode: Int = 0): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (tab.isNotBlank()) putExtra(MainActivity.EXTRA_OPEN_TAB, tab)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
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

    fun hotWaterActionIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, HotWaterWidgetProvider::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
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
        WeeklyGridWidgetProvider::class.java,
        CampusLiveWidgetProvider::class.java,
        HotWaterWidgetProvider::class.java,
        CampusBarWidgetProvider::class.java,
        ExamCountdownWidgetProvider::class.java,
    )

    private const val COLOR_EXAM_RED = 0xFFDC2626.toInt()
    private const val COLOR_EXAM_RED_DARK = 0xFFF87171.toInt()
    private const val COLOR_ONGOING_GREEN = 0xFF16A34A.toInt()
    private const val COLOR_ONGOING_GREEN_DARK = 0xFF4ADE80.toInt()
    private const val COLOR_PRIMARY_BLUE = 0xFF1F5EFF.toInt()

    private fun isDarkMode(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    private fun textPrimary(context: Context): Int =
        ContextCompat.getColor(context, R.color.widget_text_primary)

    private fun textMuted(context: Context): Int =
        if (isDarkMode(context)) 0xFF94A3B8.toInt() else 0xFF8A94A6.toInt()

    private fun primaryAccent(context: Context): Int =
        ContextCompat.getColor(context, R.color.widget_accent_blue)

    private fun ongoingGreen(context: Context): Int =
        if (isDarkMode(context)) COLOR_ONGOING_GREEN_DARK else COLOR_ONGOING_GREEN

    private fun examRed(context: Context): Int =
        if (isDarkMode(context)) COLOR_EXAM_RED_DARK else COLOR_EXAM_RED

    private fun safeSnapshot(context: Context): WidgetSnapshot =
        runCatching { WidgetDataHelper.loadSnapshot(context.applicationContext) }.getOrElse {
            val today = LocalDate.now()
            val fmt = DateTimeFormatter.ofPattern("M/d")
            val cnFmt = DateTimeFormatter.ofPattern("M月d日")
            val dayLbl = WeekMath.dayLabel(today.dayOfWeek.value)
            WidgetSnapshot(
                currentWeek = 1,
                weekPill = "第1周",
                weekLabel = dayLbl,
                dateHeader = "${today.format(cnFmt)} $dayLbl",
                dateLabel = today.format(fmt),
                todayTitle = "今日 ${today.format(fmt)}",
                tomorrowTitle = "明日 ${today.plusDays(1).format(fmt)}",
                nextCourse = null,
                nextIsTomorrow = false,
                todayRemaining = emptyList(),
                todayAll = emptyList(),
                tomorrowAll = emptyList(),
                timetable = Timetable(),
                today = today,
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
            WeeklyGridWidgetProvider::class.java -> renderWeeklyGrid(context, snapshot)
            CampusLiveWidgetProvider::class.java -> renderCampusLive(context, snapshot)
            HotWaterWidgetProvider::class.java -> renderHotWater(context, snapshot)
            CampusBarWidgetProvider::class.java -> renderCampusBar(context, snapshot)
            ExamCountdownWidgetProvider::class.java -> renderExamCountdown(context, snapshot)
            else -> null
        }

    fun updateHotWaterBusy(context: Context) {
        val appContext = context.applicationContext
        val mgr = AppWidgetManager.getInstance(appContext)
        val ids = runCatching {
            mgr.getAppWidgetIds(ComponentName(appContext, HotWaterWidgetProvider::class.java))
        }.getOrNull() ?: intArrayOf()
        if (ids.isEmpty()) return
        val snapshot = safeSnapshot(appContext)
        val views = renderHotWater(appContext, snapshot, busy = true)
        ids.forEach { id -> runCatching { mgr.updateAppWidget(id, views) } }
    }

    private fun titleColorFor(context: Context, item: WidgetCourseItem): Int = when {
        item.isExam -> examRed(context)
        item.isFinished -> textMuted(context)
        else -> textPrimary(context)
    }

    private fun barColorFor(item: WidgetCourseItem): Int =
        if (item.isFinished) 0xFFB8C0CC.toInt() else item.accentColor

    fun renderNextCourse(context: Context, s: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_next_course).apply {
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context, "timetable", 10))
            setTextViewText(R.id.widget_week, s.weekLabel)
            val next = s.nextCourse
            if (next != null) {
                val tag = when {
                    s.nextIsTomorrow -> "明日"
                    next.isOngoing -> "上课中"
                    else -> next.periodRange
                }
                setTextViewText(R.id.widget_status, tag)
                setTextColor(
                    R.id.widget_status,
                    if (next.isOngoing) ongoingGreen(context) else primaryAccent(context),
                )
                setInt(R.id.widget_bar, "setColorFilter", next.accentColor)
                setViewVisibility(R.id.widget_bar, View.VISIBLE)
                setTextViewText(R.id.widget_title, next.name)
                setTextColor(R.id.widget_title, if (next.isExam) examRed(context) else textPrimary(context))
                setTextViewText(R.id.widget_subtitle, "${next.timeRange} · ${next.location}")
            } else {
                setTextViewText(R.id.widget_status, s.weekPill)
                setTextColor(R.id.widget_status, primaryAccent(context))
                setViewVisibility(R.id.widget_bar, View.GONE)
                setTextViewText(R.id.widget_title, if (s.todayAll.isEmpty()) "今日无课" else "今日已结课")
                setTextColor(R.id.widget_title, textPrimary(context))
                setTextViewText(R.id.widget_subtitle, s.dateHeader)
            }
        }

    fun renderCompactToday(context: Context, s: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_compact_today).apply {
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context, "timetable", 11))
            val showTomorrow = s.todayRemaining.isEmpty() && s.tomorrowAll.isNotEmpty()
            val list = when {
                s.todayRemaining.isNotEmpty() -> s.todayRemaining
                showTomorrow -> s.tomorrowAll
                else -> s.todayAll
            }
            setTextViewText(
                R.id.widget_header,
                if (showTomorrow) s.tomorrowTitle else s.todayTitle,
            )
            setTextViewText(R.id.widget_week_badge, s.weekPill)

            val rowIds = listOf(R.id.row_1, R.id.row_2, R.id.row_3)
            val barIds = listOf(R.id.row_1_bar, R.id.row_2_bar, R.id.row_3_bar)
            val titleIds = listOf(R.id.row_1_title, R.id.row_2_title, R.id.row_3_title)
            val subIds = listOf(R.id.row_1_sub, R.id.row_2_sub, R.id.row_3_sub)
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
                        setInt(barIds[i], "setColorFilter", barColorFor(item))
                        setTextViewText(titleIds[i], item.name)
                        setTextColor(titleIds[i], titleColorFor(context, item))
                        setTextViewText(subIds[i], "${item.timeRange} · ${item.location}")
                    }
                }
            }
        }

    fun renderTwoDay(context: Context, s: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_two_day).apply {
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context, "timetable", 12))
            val todayList = s.todayRemaining.ifEmpty { s.todayAll }
            setTextViewText(R.id.col_today_title, s.todayTitle)
            setTextViewText(R.id.col_today_count, if (s.todayAll.isEmpty()) "" else "${s.todayAll.size}节")
            bindTwoDayColumn(
                context = context,
                items = todayList,
                emptyId = R.id.col_today_empty,
                rowIds = listOf(R.id.td_row_1, R.id.td_row_2, R.id.td_row_3),
                barIds = listOf(R.id.td_bar_1, R.id.td_bar_2, R.id.td_bar_3),
                titleIds = listOf(R.id.td_t_1, R.id.td_t_2, R.id.td_t_3),
                subIds = listOf(R.id.td_s_1, R.id.td_s_2, R.id.td_s_3),
            )

            setTextViewText(R.id.col_tomorrow_title, s.tomorrowTitle)
            setTextViewText(R.id.col_tomorrow_count, if (s.tomorrowAll.isEmpty()) "" else "${s.tomorrowAll.size}节")
            bindTwoDayColumn(
                context = context,
                items = s.tomorrowAll,
                emptyId = R.id.col_tomorrow_empty,
                rowIds = listOf(R.id.tm_row_1, R.id.tm_row_2, R.id.tm_row_3),
                barIds = listOf(R.id.tm_bar_1, R.id.tm_bar_2, R.id.tm_bar_3),
                titleIds = listOf(R.id.tm_t_1, R.id.tm_t_2, R.id.tm_t_3),
                subIds = listOf(R.id.tm_s_1, R.id.tm_s_2, R.id.tm_s_3),
            )
        }

    private fun RemoteViews.bindTwoDayColumn(
        context: Context,
        items: List<WidgetCourseItem>,
        emptyId: Int,
        rowIds: List<Int>,
        barIds: List<Int>,
        titleIds: List<Int>,
        subIds: List<Int>,
    ) {
        if (items.isEmpty()) {
            setViewVisibility(emptyId, View.VISIBLE)
            rowIds.forEach { setViewVisibility(it, View.GONE) }
            return
        }
        setViewVisibility(emptyId, View.GONE)
        for (i in rowIds.indices) {
            val item = items.getOrNull(i)
            if (item == null) {
                setViewVisibility(rowIds[i], View.GONE)
            } else {
                setViewVisibility(rowIds[i], View.VISIBLE)
                setInt(barIds[i], "setColorFilter", barColorFor(item))
                setTextViewText(titleIds[i], item.name)
                setTextColor(titleIds[i], titleColorFor(context, item))
                setTextViewText(subIds[i], "${item.startTime} · ${item.location}")
            }
        }
    }

    fun renderSplitDashboard(context: Context, s: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_split_dashboard).apply {
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context, "home", 13))
            setOnClickPendingIntent(R.id.btn_refresh, WidgetDataHelper.refreshBroadcastIntent(context))
            setTextViewText(R.id.left_header, s.weekLabel)
            val leftList = s.todayRemaining.ifEmpty { s.todayAll }
            val tIds = listOf(R.id.left_c1, R.id.left_c2, R.id.left_c3)
            val sIds = listOf(R.id.left_s1, R.id.left_s2, R.id.left_s3)
            if (leftList.isEmpty()) {
                setTextViewText(R.id.left_c1, "今日无课")
                setTextColor(R.id.left_c1, textPrimary(context))
                setTextViewText(R.id.left_s1, if (s.tomorrowAll.isNotEmpty()) "明日 ${s.tomorrowAll.size} 节" else s.dateHeader)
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
                        setTextColor(tIds[i], titleColorFor(context, item))
                        setTextViewText(sIds[i], "${item.timeRange} · ${item.location}")
                    }
                }
            }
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
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context, "timetable", 14))
            setOnClickPendingIntent(R.id.daily_refresh, WidgetDataHelper.refreshBroadcastIntent(context))
            setTextViewText(R.id.daily_header, s.dateHeader)
            setTextViewText(R.id.daily_week_badge, s.weekPill)
            val rows = listOf(R.id.d_row_1, R.id.d_row_2, R.id.d_row_3, R.id.d_row_4, R.id.d_row_5, R.id.d_row_6)
            val bars = listOf(R.id.d_bar_1, R.id.d_bar_2, R.id.d_bar_3, R.id.d_bar_4, R.id.d_bar_5, R.id.d_bar_6)
            val starts = listOf(R.id.d_start_1, R.id.d_start_2, R.id.d_start_3, R.id.d_start_4, R.id.d_start_5, R.id.d_start_6)
            val ends = listOf(R.id.d_end_1, R.id.d_end_2, R.id.d_end_3, R.id.d_end_4, R.id.d_end_5, R.id.d_end_6)
            val titles = listOf(R.id.d_t_1, R.id.d_t_2, R.id.d_t_3, R.id.d_t_4, R.id.d_t_5, R.id.d_t_6)
            val subs = listOf(R.id.d_s_1, R.id.d_s_2, R.id.d_s_3, R.id.d_s_4, R.id.d_s_5, R.id.d_s_6)
            val tags = listOf(R.id.d_tag_1, R.id.d_tag_2, R.id.d_tag_3, R.id.d_tag_4, R.id.d_tag_5, R.id.d_tag_6)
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
                        setInt(bars[i], "setColorFilter", barColorFor(item))
                        setTextViewText(starts[i], item.startTime)
                        setTextColor(starts[i], if (item.isFinished) textMuted(context) else textPrimary(context))
                        setTextViewText(ends[i], item.endTime)
                        setTextViewText(titles[i], item.name)
                        setTextColor(titles[i], titleColorFor(context, item))
                        val meta = listOf(item.location, item.teacher)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                        setTextViewText(subs[i], meta)
                        val tag = when {
                            item.isOngoing -> "上课中"
                            item.isFinished -> "已结束"
                            else -> item.periodRange
                        }
                        setTextViewText(tags[i], tag)
                        setTextColor(
                            tags[i],
                            when {
                                item.isOngoing -> ongoingGreen(context)
                                item.isFinished -> textMuted(context)
                                else -> primaryAccent(context)
                            },
                        )
                    }
                }
            }
        }

    fun renderFullDay4x2(context: Context, s: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_full_day_4x2).apply {
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context, "timetable", 15))
            setOnClickPendingIntent(R.id.full4x2_refresh, WidgetDataHelper.refreshBroadcastIntent(context))
            setTextViewText(R.id.full4x2_header, s.dateHeader)
            val list = s.todayAll
            setTextViewText(
                R.id.full4x2_count,
                "${s.weekPill} · ${list.size}节",
            )
            val rows = listOf(R.id.f42_row_1, R.id.f42_row_2, R.id.f42_row_3)
            val items = listOf(
                R.id.f42_item_1, R.id.f42_item_2, R.id.f42_item_3,
                R.id.f42_item_4, R.id.f42_item_5, R.id.f42_item_6,
            )
            val bars = listOf(
                R.id.f42_bar_1, R.id.f42_bar_2, R.id.f42_bar_3,
                R.id.f42_bar_4, R.id.f42_bar_5, R.id.f42_bar_6,
            )
            val titles = listOf(
                R.id.f42_title_1, R.id.f42_title_2, R.id.f42_title_3,
                R.id.f42_title_4, R.id.f42_title_5, R.id.f42_title_6,
            )
            val metas = listOf(
                R.id.f42_meta_1, R.id.f42_meta_2, R.id.f42_meta_3,
                R.id.f42_meta_4, R.id.f42_meta_5, R.id.f42_meta_6,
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
                                setInt(bars[idx], "setColorFilter", barColorFor(c))
                                setTextViewText(titles[idx], c.name)
                                setTextColor(titles[idx], titleColorFor(context, c))
                                setTextViewText(metas[idx], "${c.timeRange} · ${c.location}")
                            }
                        }
                    }
                }
            }
        }

    /**
     * 拾光课表风格 4×4 本周课表网格（支持深色/浅色自适应与同时间并排展示）：
     */
    fun renderWeeklyGrid(context: Context, s: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_weekly_grid).apply {
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context, "timetable", 16))
            setOnClickPendingIntent(R.id.weekly_refresh, WidgetDataHelper.refreshBroadcastIntent(context))
            setTextViewText(R.id.weekly_date, s.dateHeader)
            setTextViewText(R.id.weekly_week_badge, s.weekPill)
            val bmp = drawWeeklyGridBitmap(s.timetable, s.currentWeek, s.today, isDarkMode(context))
            setImageViewBitmap(R.id.weekly_grid_image, bmp)
        }

    private fun drawWeeklyGridBitmap(
        timetable: Timetable,
        week: Int,
        today: LocalDate,
        darkMode: Boolean,
    ): Bitmap {
        val width = 960
        val height = 960
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val weekCourses = timetable.coursesIn(week)
        val hasWeekendCourses = weekCourses.any { c ->
            c.effectiveSlots.any { it.occursIn(week, c.weeks) && (it.day == 6 || it.day == 7) }
        }
        val todayIso = today.dayOfWeek.value
        val showWeekend = hasWeekendCourses || todayIso >= 6
        val days = if (showWeekend) (1..7).toList() else (1..5).toList()
        val periodCount = timetable.periodCount.coerceIn(8, 12)

        val leftW = 54f
        val headerH = 68f
        val colW = (width - leftW) / days.size.toFloat()
        val rowH = (height - headerH) / periodCount.toFloat()

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (darkMode) Color.parseColor("#24FFFFFF") else Color.parseColor("#1A0F172A")
            strokeWidth = 1.5f
        }
        val todayColBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (darkMode) Color.parseColor("#1E60A5FA") else Color.parseColor("#121F5EFF")
            style = Paint.Style.FILL
        }
        val todayPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (darkMode) Color.parseColor("#3B82F6") else COLOR_PRIMARY_BLUE
            style = Paint.Style.FILL
        }
        val dayTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 23f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val dateTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 18f
            textAlign = Paint.Align.CENTER
        }
        val periodTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (darkMode) Color.parseColor("#94A3B8") else Color.parseColor("#64748B")
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }

        val semStart = WeekMath.parseDate(timetable.semesterStart)

        // 1. 星期表头与今日列底色
        days.forEachIndexed { idx, isoDay ->
            val x0 = leftW + idx * colW
            val cx = x0 + colW / 2f
            val isToday = isoDay == todayIso
            if (isToday) {
                canvas.drawRect(x0, headerH, x0 + colW, height.toFloat(), todayColBg)
                val pillRect = RectF(x0 + 8f, 6f, x0 + colW - 8f, headerH - 6f)
                canvas.drawRoundRect(pillRect, 14f, 14f, todayPillPaint)
            }
            dayTextPaint.color = when {
                isToday -> Color.WHITE
                darkMode -> Color.parseColor("#F1F5F9")
                else -> Color.parseColor("#1E293B")
            }
            dateTextPaint.color = when {
                isToday -> Color.parseColor("#DCE8FF")
                darkMode -> Color.parseColor("#94A3B8")
                else -> Color.parseColor("#64748B")
            }
            canvas.drawText(WeekMath.dayLabel(isoDay).removePrefix("周"), cx, 32f, dayTextPaint)
            val date = semStart?.let { WeekMath.dateOfWeekDay(it, week, isoDay, 1) }
            if (date != null) {
                canvas.drawText("${date.monthValue}/${date.dayOfMonth}", cx, 56f, dateTextPaint)
            }
        }

        // 2. 节次编号与细网格线
        canvas.drawLine(0f, headerH, width.toFloat(), headerH, linePaint)
        for (p in 1..periodCount) {
            val y0 = headerH + (p - 1) * rowH
            val cy = y0 + rowH / 2f + 7f
            canvas.drawText(p.toString(), leftW / 2f, cy, periodTextPaint)
            if (p < periodCount) {
                canvas.drawLine(leftW, y0 + rowH, width.toFloat(), y0 + rowH, linePaint)
            }
        }
        for (idx in 1 until days.size) {
            val x = leftW + idx * colW
            canvas.drawLine(x, headerH, x, height.toFloat(), linePaint)
        }

        // 3. 彩色圆角课程卡片
        val cardFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val baseTitleSize = if (days.size == 7) 19f else 22f
        val baseLocSize = if (days.size == 7) 16f else 18f
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = baseTitleSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
        val locPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = baseLocSize
            textAlign = Paint.Align.LEFT
        }

        days.forEachIndexed { colIdx, isoDay ->
            val dayPairs = weekCourses.flatMap { course ->
                course.effectiveSlots
                    .filter { it.day == isoDay && it.occursIn(week, course.weeks) }
                    .map { slot -> course to slot }
            }
            val placements = TimetableOverlapLayout.layout(
                items = dayPairs,
                periodCount = periodCount,
                startPeriodOf = { it.second.startPeriod },
                endPeriodOf = { it.second.endPeriod },
            )
            placements.forEach { placement ->
                val (course, _) = placement.item
                val isExam = course.name.startsWith("【考试】") || course.name.startsWith("[考试]")
                val cIdx = normalizedColor(if (isExam) 13 else course.color)
                val barColor = if (isExam) {
                    if (darkMode) COLOR_EXAM_RED_DARK else COLOR_EXAM_RED
                } else {
                    WidgetDataHelper.COURSE_ACCENT_BARS[cIdx]
                }
                val fillColor = when {
                    isExam -> if (darkMode) 0xFF5C1D28.toInt() else 0xFFFFD6DC.toInt()
                    course.customColor != null -> course.customColor!!.toInt()
                    darkMode -> (barColor and 0x00FFFFFF) or 0x42000000
                    else -> WidgetDataHelper.COURSE_CARD_FILLS[cIdx]
                }
                val textColor = when {
                    isExam -> if (darkMode) 0xFFFFE4E8.toInt() else 0xFF881326.toInt()
                    darkMode -> 0xFFF1F5F9.toInt()
                    else -> WidgetDataHelper.COURSE_CARD_TEXTS[cIdx]
                }

                val sP = placement.startPeriod
                val eP = placement.endPeriod
                val subColW = colW / placement.columnCount.toFloat()
                val leftInset = if (placement.columnIndex == 0) 4f else 1.5f
                val rightInset = if (placement.columnIndex + placement.columnSpan == placement.columnCount) 4f else 1.5f
                val rect = RectF(
                    leftW + colIdx * colW + placement.columnIndex * subColW + leftInset,
                    headerH + (sP - 1) * rowH + 3f,
                    leftW + colIdx * colW + (placement.columnIndex + placement.columnSpan) * subColW - rightInset,
                    headerH + eP * rowH - 3f,
                )
                val isSplit = placement.columnCount > 1 && placement.columnSpan < placement.columnCount
                val radius = if (isSplit) 10f else 14f
                cardFillPaint.color = fillColor
                canvas.drawRoundRect(rect, radius, radius, cardFillPaint)
                if (isExam) {
                    cardBorderPaint.color = COLOR_EXAM_RED
                    canvas.drawRoundRect(rect, radius, radius, cardBorderPaint)
                } else if (!isSplit) {
                    // 左侧色条强调（拾光风格）
                    cardFillPaint.color = barColor
                    val barRect = RectF(rect.left + 4f, rect.top + 8f, rect.left + 9f, rect.bottom - 8f)
                    canvas.drawRoundRect(barRect, 3f, 3f, cardFillPaint)
                }

                val fontScale = when {
                    placement.columnCount >= 3 && placement.columnSpan == 1 -> 0.72f
                    isSplit -> 0.84f
                    else -> 1f
                }
                titlePaint.textSize = baseTitleSize * fontScale
                locPaint.textSize = baseLocSize * fontScale
                val textLeft = rect.left + if (isSplit) 6f else 14f
                val availW = (rect.width() - if (isSplit) 10f else 20f).coerceAtLeast(18f)
                titlePaint.color = textColor
                locPaint.color = (textColor and 0x00FFFFFF) or 0xCC000000.toInt()

                val lines = wrapText(course.name, titlePaint, availW, maxLines = if (eP - sP >= 1) 3 else 2)
                var ty = rect.top + titlePaint.textSize + 4f
                val lineStep = titlePaint.textSize + 3.5f
                for (line in lines) {
                    if (ty > rect.bottom - 6f) break
                    canvas.drawText(line, textLeft, ty, titlePaint)
                    ty += lineStep
                }
                val loc = course.location.trim().replaceFirst(Regex("^本部[\\s·-]+"), "")
                if (loc.isNotBlank() && ty + 3f < rect.bottom - 5f) {
                    val locLines = wrapText("@$loc", locPaint, availW, maxLines = 2)
                    for (ll in locLines) {
                        if (ty > rect.bottom - 5f) break
                        canvas.drawText(ll, textLeft, ty, locPaint)
                        ty += locPaint.textSize + 2.5f
                    }
                }
            }
        }
        return bmp
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        if (text.isBlank() || maxLines <= 0) return emptyList()
        val lines = mutableListOf<String>()
        var start = 0
        while (start < text.length && lines.size < maxLines) {
            val count = paint.breakText(text, start, text.length, true, maxWidth, null)
            if (count <= 0) break
            var end = start + count
            if (lines.size == maxLines - 1 && end < text.length) {
                val trimmed = text.substring(start, (end - 1).coerceAtLeast(start)) + "…"
                lines += trimmed
            } else {
                lines += text.substring(start, end)
            }
            start = end
        }
        return lines
    }

    fun renderCampusLive(context: Context, s: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_campus_live).apply {
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context, "home", 17))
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

    fun renderHotWater(context: Context, s: WidgetSnapshot, busy: Boolean = false): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_hotwater).apply {
            val hw = s.campus.hotWater
            val openHotWater = WidgetDataHelper.launchAppIntent(context, "hotwater", 20)
            setOnClickPendingIntent(R.id.widget_root, openHotWater)
            setOnClickPendingIntent(
                R.id.hw_refresh,
                WidgetDataHelper.hotWaterActionIntent(context, WidgetDataHelper.ACTION_HOTWATER_REFRESH, 121),
            )

            val badgeText = when {
                busy -> "同步中"
                !hw.signedIn -> "未登录"
                hw.deviceId.isBlank() -> "未绑定"
                hw.isRunning -> "运行中"
                else -> "待机"
            }
            val statusText = when {
                busy -> "正在处理..."
                !hw.signedIn -> "热水未登录"
                hw.deviceId.isBlank() -> "未绑定设备"
                hw.isRunning -> "热水已开"
                else -> "热水已关"
            }
            val deviceText = when {
                !hw.signedIn -> "点击登录惠生活"
                hw.deviceName.isNotBlank() -> hw.deviceName
                hw.accountName.isNotBlank() -> hw.accountName
                else -> "淋浴器"
            }
            setTextViewText(R.id.hw_badge, badgeText)
            setTextColor(
                R.id.hw_badge,
                when {
                    hw.isRunning -> examRed(context)
                    hw.signedIn -> primaryAccent(context)
                    else -> textMuted(context)
                },
            )
            setTextViewText(R.id.hw_status, statusText)
            setTextColor(
                R.id.hw_status,
                if (hw.isRunning) ongoingGreen(context) else textPrimary(context),
            )
            setTextViewText(R.id.hw_device, deviceText)

            val canToggle = hw.signedIn && hw.deviceId.isNotBlank() && !busy
            if (canToggle) {
                setTextViewText(R.id.hw_action_btn, if (hw.isRunning) "关闭热水" else "一键开启")
                setInt(
                    R.id.hw_action_btn,
                    "setBackgroundResource",
                    if (hw.isRunning) R.drawable.widget_hotwater_btn_active else R.drawable.widget_hotwater_btn_idle,
                )
                setTextColor(R.id.hw_action_btn, Color.WHITE)
                setOnClickPendingIntent(
                    R.id.hw_action_btn,
                    WidgetDataHelper.hotWaterActionIntent(context, WidgetDataHelper.ACTION_HOTWATER_TOGGLE, 120),
                )
            } else {
                setTextViewText(
                    R.id.hw_action_btn,
                    when {
                        busy -> "处理中..."
                        !hw.signedIn -> "前往登录"
                        else -> "绑定设备"
                    },
                )
                setInt(R.id.hw_action_btn, "setBackgroundResource", R.drawable.widget_hotwater_btn_muted)
                setTextColor(R.id.hw_action_btn, textPrimary(context))
                setOnClickPendingIntent(R.id.hw_action_btn, openHotWater)
            }
        }

    fun renderCampusBar(context: Context, s: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_campus_bar).apply {
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context, "home", 21))
            setOnClickPendingIntent(R.id.bar_tile_hotwater, WidgetDataHelper.launchAppIntent(context, "hotwater", 22))
            setTextViewText(R.id.bar_power_label, s.campus.dormLabel.take(4))
            setTextViewText(R.id.bar_power_val, s.campus.powerText)
            setTextViewText(R.id.bar_net_label, "网费")
            setTextViewText(R.id.bar_net_val, s.campus.netBalanceText)
            setTextViewText(R.id.bar_charger_label, s.campus.chargerLabel.take(4))
            setTextViewText(R.id.bar_charger_val, s.campus.chargerFreeText)
            val hw = s.campus.hotWater
            val hwText = when {
                !hw.signedIn -> "未登录"
                hw.isRunning -> "已开启"
                hw.deviceId.isBlank() -> "未绑定"
                else -> "待机"
            }
            setTextViewText(R.id.bar_hw_label, "热水")
            setTextViewText(R.id.bar_hw_val, hwText)
            setTextColor(
                R.id.bar_hw_val,
                when {
                    hw.isRunning -> ongoingGreen(context)
                    hw.signedIn -> primaryAccent(context)
                    else -> textMuted(context)
                },
            )
        }

    fun renderExamCountdown(context: Context, s: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_exam_countdown).apply {
            setOnClickPendingIntent(R.id.widget_root, WidgetDataHelper.launchAppIntent(context, "home", 23))
            val exam = s.campus.nextExam
            if (exam != null) {
                if (exam.daysUntil <= 0L) {
                    setTextViewText(R.id.exam_days_num, "今")
                    setTextViewText(R.id.exam_days_unit, "天开考")
                } else {
                    setTextViewText(R.id.exam_days_num, exam.daysUntil.toString())
                    setTextViewText(R.id.exam_days_unit, "天后")
                }
                setTextViewText(R.id.exam_name, exam.name)
                setTextColor(R.id.exam_name, textPrimary(context))
                val meta = listOf(exam.timeText, exam.roomText)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                setTextViewText(R.id.exam_meta, meta)
            } else {
                setTextViewText(R.id.exam_days_num, "✓")
                setTextViewText(R.id.exam_days_unit, "待考")
                setTextViewText(R.id.exam_name, "暂无待考")
                setTextColor(R.id.exam_name, textPrimary(context))
                setTextViewText(R.id.exam_meta, s.dateHeader)
            }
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
class WeeklyGridWidgetProvider : BaseScheduleWidgetProvider()
class CampusLiveWidgetProvider : BaseScheduleWidgetProvider()
class CampusBarWidgetProvider : BaseScheduleWidgetProvider()
class ExamCountdownWidgetProvider : BaseScheduleWidgetProvider()

class HotWaterWidgetProvider : BaseScheduleWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action != WidgetDataHelper.ACTION_HOTWATER_TOGGLE &&
            action != WidgetDataHelper.ACTION_HOTWATER_REFRESH
        ) {
            return
        }
        val appContext = context.applicationContext
        val pending = goAsync()
        WidgetUpdater.updateHotWaterBusy(appContext)
        widgetScope.launch {
            try {
                val res = if (action == WidgetDataHelper.ACTION_HOTWATER_TOGGLE) {
                    HotWaterWidgetBridge.toggleWater(appContext)
                } else {
                    HotWaterWidgetBridge.syncStatus(appContext)
                }
                WidgetUpdater.refreshAll(appContext)
                if (res.message.isNotBlank()) {
                    Handler(Looper.getMainLooper()).post {
                        Toast.makeText(appContext, res.message, Toast.LENGTH_SHORT).show()
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
