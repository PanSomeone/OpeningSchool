package com.openschedule.core.model

/**
 * Deduplication and in-place upgrade helpers when importing exams or calendar
 * events into a [Timetable].
 */
object TimetableExamDedup {

    enum class Action { ADDED, UPDATED, DUPLICATE }

    data class UpsertResult(
        val courses: List<Course>,
        val action: Action,
        val target: Course,
    )

    private val LEADING_EXAM_PREFIX = Regex(
        """^(?:【考试】|\[考试]|期末考试[:：]|期中考试[:：]|补考[:：]|考试[:：])\s*""",
    )
    private val TRAILING_EXAM_SUFFIX = Regex(
        """\s*(?:[（(][^）)]*(?:考试|期末|期中|补考|重修)[^）)]*[）)]|【考试】|\[考试])\s*$""",
    )
    private val ISO_DATE_REGEX = Regex("""\b(\d{4}-\d{2}-\d{2})\b""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    fun isExamEntry(
        name: String,
        teacher: String = "",
        note: String = "",
        id: String = "",
    ): Boolean {
        val n = name.trim()
        val t = teacher.trim()
        val nt = note.trim()
        return n.startsWith("【考试】") ||
            n.startsWith("[考试]") ||
            id.startsWith("exam_") ||
            nt.contains("考试") ||
            t == "考试" ||
            t == "个人考试" ||
            t.contains("考试") ||
            t.contains("期末") ||
            t.contains("期中") ||
            t.contains("补考") ||
            n.contains("考试") ||
            n.contains("期末") ||
            n.contains("期中") ||
            n.contains("补考")
    }

    fun isExamCourse(course: Course): Boolean =
        isExamEntry(course.name, course.teacher, course.note, course.id)

    fun canonicalExamName(rawName: String): String {
        val cleaned = stripExamMarkers(rawName)
        return "【考试】${cleaned.ifBlank { rawName.trim() }}"
    }

    fun normalizeExamBaseName(rawName: String): String =
        stripExamMarkers(rawName)
            .replace('（', '(')
            .replace('）', ')')
            .replace(WHITESPACE_REGEX, "")
            .lowercase()

    fun extractIsoDate(text: String): String? =
        ISO_DATE_REGEX.find(text)?.groupValues?.getOrNull(1)

    fun findDuplicateIndex(
        existingCourses: List<Course>,
        incoming: Course,
        incomingDate: String = "",
    ): Int {
        if (isExamCourse(incoming)) {
            val targetBase = normalizeExamBaseName(incoming.name)
            if (targetBase.isBlank()) return -1
            val incDate = incomingDate.trim().ifBlank { extractIsoDate(incoming.note).orEmpty() }
            val incSlots = incoming.effectiveSlots

            return existingCourses.indexOfFirst { existing ->
                if (!isExamCourse(existing)) return@indexOfFirst false
                if (normalizeExamBaseName(existing.name) != targetBase) return@indexOfFirst false

                val curDate = extractIsoDate(existing.note).orEmpty()
                if (incDate.isNotBlank() && curDate.isNotBlank()) {
                    return@indexOfFirst incDate == curDate
                }

                existing.effectiveSlots.any { curSlot ->
                    val curWeeks = curSlot.weeks.ifEmpty { existing.weeks }
                    incSlots.any { incSlot ->
                        val incWeeks = incSlot.weeks.ifEmpty { incoming.weeks }
                        curSlot.day == incSlot.day && weeksOverlap(curWeeks, incWeeks)
                    }
                }
            }
        }

        val targetName = normalizeGenericName(incoming.name)
        if (targetName.isBlank()) return -1
        val incSlots = incoming.effectiveSlots
        return existingCourses.indexOfFirst { existing ->
            if (normalizeGenericName(existing.name) != targetName) return@indexOfFirst false
            existing.effectiveSlots.any { curSlot ->
                val curWeeks = curSlot.weeks.ifEmpty { existing.weeks }
                incSlots.any { incSlot ->
                    val incWeeks = incSlot.weeks.ifEmpty { incoming.weeks }
                    curSlot.day == incSlot.day &&
                        curSlot.startPeriod <= incSlot.endPeriod &&
                        incSlot.startPeriod <= curSlot.endPeriod &&
                        weeksOverlap(curWeeks, incWeeks)
                }
            }
        }
    }

    fun upsertCourse(
        existingCourses: List<Course>,
        incoming: Course,
        incomingDate: String = "",
    ): UpsertResult {
        val dupIdx = findDuplicateIndex(existingCourses, incoming, incomingDate)
        if (dupIdx < 0) {
            return UpsertResult(
                courses = existingCourses + incoming,
                action = Action.ADDED,
                target = incoming,
            )
        }
        val current = existingCourses[dupIdx]
        if (isExamCourse(incoming) && shouldUpgradeExam(current, incoming)) {
            val upgraded = mergeExamCourse(current, incoming)
            val updatedList = existingCourses.toMutableList().apply { set(dupIdx, upgraded) }
            return UpsertResult(
                courses = updatedList,
                action = Action.UPDATED,
                target = upgraded,
            )
        }
        return UpsertResult(
            courses = existingCourses,
            action = Action.DUPLICATE,
            target = current,
        )
    }

    private fun stripExamMarkers(rawName: String): String {
        var cur = rawName.trim()
        var prev: String
        do {
            prev = cur
            cur = cur.replace(LEADING_EXAM_PREFIX, "").trim()
            cur = cur.replace(TRAILING_EXAM_SUFFIX, "").trim()
        } while (cur != prev)
        return cur
    }

    private fun normalizeGenericName(rawName: String): String =
        rawName.trim()
            .replace('（', '(')
            .replace('）', ')')
            .replace(WHITESPACE_REGEX, "")
            .lowercase()

    private fun weeksOverlap(a: Set<Int>, b: Set<Int>): Boolean =
        a.isEmpty() || b.isEmpty() || a.any { it in b }

    private fun isCalendarPlaceholder(course: Course): Boolean =
        course.id.startsWith("cal_") ||
            course.note.contains("校历同步") ||
            course.location == "校历安排" ||
            course.teacher == "华农校历"

    private fun shouldUpgradeExam(current: Course, incoming: Course): Boolean {
        val curIsPlaceholder = isCalendarPlaceholder(current)
        val incIsPlaceholder = isCalendarPlaceholder(incoming)
        if (curIsPlaceholder && !incIsPlaceholder) return true
        if (!curIsPlaceholder && incIsPlaceholder) return false
        if (current.weeks.isEmpty() && incoming.weeks.isNotEmpty()) return true
        if (current.location.isBlank() && incoming.location.isNotBlank()) return true
        if (extractIsoDate(current.note) == null && extractIsoDate(incoming.note) != null) return true
        return false
    }

    private fun mergeExamCourse(current: Course, incoming: Course): Course {
        val preferIncomingLocation = incoming.location.isNotBlank() &&
            (current.location.isBlank() || current.location == "校历安排" || isCalendarPlaceholder(current))
        val preferIncomingTeacher = incoming.teacher.isNotBlank() &&
            (current.teacher.isBlank() || current.teacher == "华农校历" || isCalendarPlaceholder(current))
        val preferIncomingNote = incoming.note.isNotBlank() &&
            (current.note.isBlank() || current.note.contains("校历同步") || extractIsoDate(current.note) == null)
        val preferIncomingSchedule = isCalendarPlaceholder(current) || current.weeks.isEmpty()
        return current.copy(
            name = canonicalExamName(incoming.name),
            teacher = if (preferIncomingTeacher) incoming.teacher else current.teacher,
            location = if (preferIncomingLocation) incoming.location else current.location,
            day = if (preferIncomingSchedule) incoming.day else current.day,
            startPeriod = if (preferIncomingSchedule) incoming.startPeriod else current.startPeriod,
            endPeriod = if (preferIncomingSchedule) incoming.endPeriod else current.endPeriod,
            weeks = if (incoming.weeks.isNotEmpty()) incoming.weeks else current.weeks,
            color = 13,
            note = if (preferIncomingNote) incoming.note else current.note,
            slots = if (preferIncomingSchedule) emptyList() else current.slots,
        )
    }
}
