package com.openschedule.feature.timetable

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.core.model.AppSettings
import com.openschedule.core.model.Course
import com.openschedule.core.model.CourseSlot
import com.openschedule.core.model.Timetable
import com.openschedule.core.model.TimetableOverlapLayout
import com.openschedule.core.model.WeekMath
import com.openschedule.core.model.normalizedColor
import com.openschedule.core.ui.LocalCourseColors
import com.openschedule.core.ui.LocalFloatingNavSpace
import com.openschedule.core.ui.LocalIsDarkTheme
import java.time.LocalDate
import java.time.LocalTime

@Composable
fun TimetableGrid(
    timetable: Timetable,
    settings: AppSettings,
    week: Int,
    modifier: Modifier = Modifier,
    onCourseClick: (Course) -> Unit,
    onEmptyClick: (day: Int, period: Int) -> Unit,
) {
    val cellHeight = settings.cellHeight
        .coerceIn(AppSettings.MIN_CELL_HEIGHT, AppSettings.MAX_CELL_HEIGHT)
        .dp
    val periods = timetable.periods
    val gridHeight = cellHeight * periods.size
    val courseTextScale = settings.courseTextScale
        .coerceIn(AppSettings.MIN_COURSE_TEXT_SCALE, AppSettings.MAX_COURSE_TEXT_SCALE)

    val visibleDays = (1..7)
        .map { WeekMath.isoDayOf(it, settings.weekStartDay) }
        .filter { settings.showWeekend || it < 6 }

    val today = LocalDate.now()
    val currentWeek = WeekMath.currentWeek(
        today = today,
        semesterStart = WeekMath.parseDate(timetable.semesterStart),
        totalWeeks = timetable.totalWeeks,
    )
    val semesterStart = WeekMath.parseDate(timetable.semesterStart)

    Column(modifier = modifier.fillMaxSize()) {
        DayHeader(
            days = visibleDays,
            week = week,
            weekStartDay = settings.weekStartDay,
            semesterStart = semesterStart,
            highlightToday = week == currentWeek,
            todayIso = today.dayOfWeek.value,
            periodColumnWidth = PERIOD_COLUMN_WIDTH,
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Box {
                    Row(modifier = Modifier.height(gridHeight)) {
                        PeriodColumn(
                            periods = periods,
                            cellHeight = cellHeight,
                            showPeriodTime = settings.showPeriodTime,
                        )
                        visibleDays.forEach { isoDay ->
                            val currentOccurrences = timetable.courses
                                .flatMap { course ->
                                    course.slotsOn(isoDay, week).map { slot ->
                                        CourseOccurrence(course, slot, isCurrentWeek = true)
                                    }
                                }
                            val otherOccurrences = if (settings.showNonCurrentWeekCourses) {
                                timetable.courses
                                    .flatMap { course ->
                                        course.effectiveSlots
                                            .filter { it.day == isoDay && !it.occursIn(week, course.weeks) }
                                            .filter { candidate ->
                                                currentOccurrences.none { cur ->
                                                    cur.slot.startPeriod <= candidate.endPeriod &&
                                                        candidate.startPeriod <= cur.slot.endPeriod
                                                }
                                            }
                                            .map { slot -> CourseOccurrence(course, slot, isCurrentWeek = false) }
                                    }
                            } else {
                                emptyList()
                            }
                            val occurrences = (currentOccurrences + otherOccurrences)
                                .sortedBy { it.slot.startPeriod }

                            DayColumn(
                                modifier = Modifier.weight(1f).height(gridHeight),
                                day = isoDay,
                                occurrences = occurrences,
                                periodCount = periods.size,
                                cellHeight = cellHeight,
                                settings = settings,
                                textScale = courseTextScale,
                                highlight = week == currentWeek && isoDay == today.dayOfWeek.value,
                                currentTimeFraction = if (week == currentWeek && isoDay == today.dayOfWeek.value) {
                                    currentTimeFraction(periods)
                                } else {
                                    null
                                },
                                onCourseClick = onCourseClick,
                                onEmptyClick = onEmptyClick,
                            )
                        }
                    }
                    val noon = timetable.noonBreakAfterPeriod
                    if (noon in 1 until periods.size) {
                        val lineColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        Canvas(modifier = Modifier.matchParentSize()) {
                            val y = size.height * noon / periods.size
                            drawLine(
                                color = lineColor,
                                start = androidx.compose.ui.geometry.Offset(0f, y),
                                end = androidx.compose.ui.geometry.Offset(size.width, y),
                                strokeWidth = 4f,
                            )
                        }
                    }
                }
                // Let the last period scroll clear of the floating nav.
                Spacer(Modifier.height(LocalFloatingNavSpace.current + 8.dp))
            }
        }
    }
}

@Composable
private fun DayHeader(
    days: List<Int>,
    week: Int,
    weekStartDay: Int,
    semesterStart: LocalDate?,
    highlightToday: Boolean,
    todayIso: Int,
    periodColumnWidth: androidx.compose.ui.unit.Dp,
) {
    Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
        ) {
            Box(modifier = Modifier.width(periodColumnWidth))
            days.forEach { isoDay ->
                val column = WeekMath.columnOf(isoDay, weekStartDay)
                val date = WeekMath.dateOfWeekDay(semesterStart, week, column, weekStartDay)
                val isToday = highlightToday && isoDay == todayIso
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = WeekMath.dayLabel(isoDay),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isToday) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Medium,
                    )
                    Text(
                        text = date?.let { "${it.monthValue}/${it.dayOfMonth}" } ?: "",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PeriodColumn(
    periods: List<com.openschedule.core.model.Period>,
    cellHeight: androidx.compose.ui.unit.Dp,
    showPeriodTime: Boolean,
) {
    Column(modifier = Modifier.width(PERIOD_COLUMN_WIDTH)) {
        periods.forEach { period ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(cellHeight)
                    .padding(horizontal = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                Text(
                    text = period.index.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    lineHeight = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (showPeriodTime && period.start.isNotBlank()) {
                    Text(
                        text = period.start,
                        fontSize = 8.sp,
                        lineHeight = 9.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (showPeriodTime && period.end.isNotBlank()) {
                    Text(
                        text = period.end,
                        fontSize = 8.sp,
                        lineHeight = 9.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private data class CourseOccurrence(
    val course: Course,
    val slot: CourseSlot,
    val isCurrentWeek: Boolean = true,
)

@Composable
private fun DayColumn(
    modifier: Modifier,
    day: Int,
    occurrences: List<CourseOccurrence>,
    periodCount: Int,
    cellHeight: androidx.compose.ui.unit.Dp,
    settings: AppSettings,
    textScale: Float,
    highlight: Boolean,
    currentTimeFraction: Float?,
    onCourseClick: (Course) -> Unit,
    onEmptyClick: (day: Int, period: Int) -> Unit,
) {
    val cellHeightPx = with(LocalDensity.current) { cellHeight.toPx() }
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    val primaryColor = MaterialTheme.colorScheme.primary
    val cornerDp = settings.courseCornerRadius
        .coerceIn(AppSettings.MIN_COURSE_CORNER_RADIUS, AppSettings.MAX_COURSE_CORNER_RADIUS)
        .dp
    val cardOpacity = settings.courseOpacity.coerceIn(AppSettings.MIN_COURSE_OPACITY, 1f)
    val placements = remember(occurrences, periodCount) {
        TimetableOverlapLayout.layout(
            items = occurrences,
            periodCount = periodCount,
            startPeriodOf = { it.slot.startPeriod },
            endPeriodOf = { it.slot.endPeriod },
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .clipToBounds()
            .pointerInput(day, placements, cellHeightPx) {
                detectTapGestures { offset ->
                    val period = (offset.y / cellHeightPx).toInt() + 1
                    val xFraction = if (size.width > 0) {
                        (offset.x / size.width.toFloat()).coerceIn(0f, 0.9999f)
                    } else {
                        0f
                    }
                    val hit = placements.firstOrNull { placement ->
                        val startFrac = placement.columnIndex.toFloat() / placement.columnCount
                        val endFrac = (placement.columnIndex + placement.columnSpan).toFloat() / placement.columnCount
                        period in placement.startPeriod..placement.endPeriod &&
                            xFraction >= startFrac &&
                            xFraction < endFrac
                    }
                    if (hit != null) {
                        onCourseClick(hit.item.course)
                    } else if (period in 1..periodCount) {
                        onEmptyClick(day, period)
                    }
                }
            },
    ) {
        if (highlight) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(primaryColor.copy(alpha = 0.06f)),
            )
        }
        if (settings.showGridLines || currentTimeFraction != null) {
            Canvas(modifier = Modifier.matchParentSize()) {
                if (settings.showGridLines) {
                    val rowHeight = size.height / periodCount.coerceAtLeast(1)
                    for (row in 1 until periodCount) {
                        val y = row * rowHeight
                        drawLine(lineColor, start = androidx.compose.ui.geometry.Offset(0f, y), end = androidx.compose.ui.geometry.Offset(size.width, y), strokeWidth = 1f)
                    }
                    drawLine(lineColor, start = androidx.compose.ui.geometry.Offset(size.width - 0.5f, 0f), end = androidx.compose.ui.geometry.Offset(size.width - 0.5f, size.height), strokeWidth = 1f)
                }
                if (currentTimeFraction != null) {
                    val y = size.height * currentTimeFraction.coerceIn(0f, 1f)
                    drawLine(
                        color = primaryColor.copy(alpha = 0.85f),
                        start = androidx.compose.ui.geometry.Offset(0f, y),
                        end = androidx.compose.ui.geometry.Offset(size.width, y),
                        strokeWidth = 3f,
                    )
                }
            }
        }

        val dayWidth = maxWidth
        placements.forEach { placement ->
            val occurrence = placement.item
            val course = occurrence.course
            val slot = occurrence.slot
            val start = placement.startPeriod
            val end = placement.endPeriod
            val isSplit = placement.columnCount > 1 && placement.columnSpan < placement.columnCount
            val slotWidth = dayWidth * placement.columnSpan / placement.columnCount
            val slotOffsetX = dayWidth * placement.columnIndex / placement.columnCount
            val startPad = if (placement.columnIndex == 0) 2.dp else 0.75.dp
            val endPad = if (placement.columnIndex + placement.columnSpan == placement.columnCount) 2.dp else 0.75.dp
            val effectiveTextScale = when {
                placement.columnCount >= 3 && placement.columnSpan == 1 -> textScale * 0.78f
                isSplit -> textScale * 0.88f
                else -> textScale
            }
            val effectiveCorner = if (placement.columnCount >= 3 && placement.columnSpan == 1) {
                cornerDp.coerceAtMost(8.dp)
            } else {
                cornerDp
            }

            TimetableCourseCard(
                name = course.name,
                teacher = course.teacher,
                location = displayLocation(course.location),
                colorIndex = course.color,
                customColor = course.customColor,
                periodSpan = end - start + 1,
                cardStyle = settings.courseCardStyle,
                textScale = effectiveTextScale,
                cornerDp = effectiveCorner,
                cardOpacity = cardOpacity,
                showTeacher = settings.showCourseTeacher,
                showLocation = settings.showCourseLocation,
                isCurrentWeek = occurrence.isCurrentWeek,
                compact = isSplit,
                modifier = Modifier
                    .width(slotWidth)
                    .height(cellHeight * (end - start + 1) - 4.dp)
                    .offset(x = slotOffsetX, y = cellHeight * (start - 1) + 2.dp)
                    .padding(start = startPad, end = endPad)
                    .semantics {
                        contentDescription =
                            "${course.name}，${WeekMath.dayLabel(slot.day)}，第${slot.startPeriod}到${slot.endPeriod}节"
                        onClick(label = "编辑课程") {
                            onCourseClick(course)
                            true
                        }
                    },
            )
        }
    }
}

@Composable
internal fun TimetableCourseCard(
    name: String,
    teacher: String,
    location: String,
    colorIndex: Int,
    customColor: Long?,
    periodSpan: Int,
    cardStyle: String,
    textScale: Float,
    cornerDp: androidx.compose.ui.unit.Dp,
    cardOpacity: Float,
    showTeacher: Boolean,
    showLocation: Boolean,
    isCurrentWeek: Boolean = true,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCourseColors.current
    val isDark = LocalIsDarkTheme.current
    val isExam = name.startsWith("【考试】") || name.startsWith("[考试]")
    val palette = colors[normalizedColor(if (isExam) 13 else colorIndex)]
    val parsedCustom = customColor?.let { Color(it.toInt()) }
    val rawBg = parsedCustom ?: if (isExam) {
        if (isDark) Color(0xFF641E28) else Color(0xFFFFD6DC)
    } else {
        palette.container
    }
    val rawFg = parsedCustom?.let {
        if (it.luminance() > 0.5f) Color(0xFF14161A) else Color.White
    } ?: if (isExam) {
        if (isDark) Color(0xFFFFE4E8) else Color(0xFF881326)
    } else {
        palette.onContainer
    }

    val effectiveAlpha = if (isCurrentWeek) cardOpacity else (cardOpacity * 0.42f)
    val containerColor = when {
        !isCurrentWeek -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = effectiveAlpha)
        cardStyle == AppSettings.CARD_STYLE_OUTLINE ->
            rawBg.copy(alpha = (effectiveAlpha * 0.34f).coerceAtLeast(0.18f))
        else -> rawBg.copy(alpha = effectiveAlpha)
    }
    val contentColor = if (!isCurrentWeek) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        rawFg
    }
    val border = when {
        !isCurrentWeek -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        isExam -> BorderStroke(1.6.dp, if (isDark) Color(0xFFFF6B7A) else Color(0xFFDC2626))
        cardStyle == AppSettings.CARD_STYLE_OUTLINE ->
            BorderStroke(1.4.dp, rawBg.copy(alpha = 0.9f))
        cardStyle == AppSettings.CARD_STYLE_GLASS ->
            BorderStroke(
                1.dp,
                if (isDark) Color.White.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.72f),
            )
        else -> null
    }

    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(cornerDp),
        border = border,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = if (compact) 2.dp else 4.dp,
                vertical = if (compact) 2.dp else 3.dp,
            ),
        ) {
            Text(
                text = if (isCurrentWeek) name else "[非本周] $name",
                fontSize = (11f * textScale).sp,
                lineHeight = (12.5f * textScale).sp,
                fontWeight = if (isExam) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = if (periodSpan >= 2) 3 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            val detailColor = LocalContentColor.current.copy(alpha = 0.85f)
            if (showTeacher && teacher.isNotBlank()) {
                Text(
                    text = teacher,
                    fontSize = (8.5f * textScale).sp,
                    lineHeight = (9.5f * textScale).sp,
                    color = detailColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (showLocation && location.isNotBlank()) {
                Text(
                    text = location,
                    fontSize = (8.5f * textScale).sp,
                    lineHeight = (9.5f * textScale).sp,
                    color = detailColor,
                    fontStyle = FontStyle.Italic,
                    maxLines = if (periodSpan >= 2) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun currentTimeFraction(periods: List<com.openschedule.core.model.Period>): Float? {
    if (periods.isEmpty()) return null
    val nowMin = LocalTime.now().let { it.hour * 60 + it.minute }
    val firstStart = parseMinutes(periods.first().start) ?: return null
    val lastEnd = parseMinutes(periods.last().end) ?: return null
    if (nowMin < firstStart || nowMin > lastEnd || lastEnd <= firstStart) return null
    return (nowMin - firstStart).toFloat() / (lastEnd - firstStart).toFloat()
}

private fun parseMinutes(hm: String): Int? {
    val parts = hm.split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    return h * 60 + m
}

private fun displayLocation(raw: String): String =
    raw.trim().replaceFirst(Regex("^本部[\\s·-]+"), "")

private val PERIOD_COLUMN_WIDTH = 56.dp
