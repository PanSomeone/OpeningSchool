package com.openschedule.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableExamDedupTest {

    @Test
    fun addingSameExamTwiceIsDeduplicated() {
        val exam = Course(
            id = "exam_1",
            name = "【考试】高等数学",
            teacher = "期末考试",
            location = "二教 201 座12",
            day = 3,
            startPeriod = 1,
            endPeriod = 2,
            weeks = setOf(18),
            color = 13,
            note = "考试时间 2026-12-30(08:30-10:30)",
        )
        val first = TimetableExamDedup.upsertCourse(emptyList(), exam, "2026-12-30")
        assertEquals(TimetableExamDedup.Action.ADDED, first.action)
        assertEquals(1, first.courses.size)

        val second = TimetableExamDedup.upsertCourse(
            first.courses,
            exam.copy(id = "exam_2"),
            "2026-12-30",
        )
        assertEquals(TimetableExamDedup.Action.DUPLICATE, second.action)
        assertEquals(1, second.courses.size)
    }

    @Test
    fun differentExamNameFormattingStillDeduplicates() {
        val existing = listOf(
            Course(
                id = "exam_old",
                name = "[考试] 线性代数 (期末考试)",
                teacher = "期末考试",
                location = "四教 105",
                day = 5,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(18),
                color = 13,
                note = "考试时间 2027-01-01(10:00-12:00)",
            ),
        )
        val incoming = Course(
            id = "exam_new",
            name = "【考试】线性代数",
            teacher = "考试",
            location = "四教 105 座8",
            day = 5,
            startPeriod = 3,
            endPeriod = 4,
            weeks = setOf(18),
            color = 13,
            note = "考试时间 2027-01-01(10:00-12:00)",
        )
        val res = TimetableExamDedup.upsertCourse(existing, incoming, "2027-01-01")
        assertEquals(TimetableExamDedup.Action.DUPLICATE, res.action)
        assertEquals(1, res.courses.size)
    }

    @Test
    fun examUpgradesCalendarPlaceholderInPlaceWithoutDuplicating() {
        val calExam = Course(
            id = "cal_abc",
            name = "【考试】数据结构",
            teacher = "华农校历",
            location = "校历安排",
            day = 2,
            startPeriod = 1,
            endPeriod = 2,
            weeks = setOf(18),
            color = 13,
            note = "校历同步·考试 · 2026-12-29",
        )
        val exactExam = Course(
            id = "exam_xyz",
            name = "【考试】数据结构",
            teacher = "期末考试",
            location = "逸夫楼 302 座18",
            day = 2,
            startPeriod = 5,
            endPeriod = 6,
            weeks = setOf(18),
            color = 13,
            note = "考试时间 2026-12-29(14:30-16:30)",
        )
        val res = TimetableExamDedup.upsertCourse(listOf(calExam), exactExam, "2026-12-29")
        assertEquals(TimetableExamDedup.Action.UPDATED, res.action)
        assertEquals(1, res.courses.size)
        assertEquals("cal_abc", res.courses.first().id)
        assertEquals("逸夫楼 302 座18", res.courses.first().location)
        assertEquals(5, res.courses.first().startPeriod)
        assertEquals(6, res.courses.first().endPeriod)
    }

    @Test
    fun calendarMergeDoesNotDuplicateAlreadyImportedExam() {
        val exactExam = Course(
            id = "exam_xyz",
            name = "【考试】大学物理",
            teacher = "期末考试",
            location = "一教 402 座5",
            day = 4,
            startPeriod = 5,
            endPeriod = 6,
            weeks = setOf(18),
            color = 13,
            note = "考试时间 2026-12-31(14:00-16:00)",
        )
        val calCandidate = Course(
            id = "cal_111",
            name = "【考试】大学物理",
            teacher = "华农校历",
            location = "校历安排",
            day = 4,
            startPeriod = 1,
            endPeriod = 2,
            weeks = setOf(18),
            color = 13,
            note = "校历同步·考试 · 2026-12-31",
        )
        val res = TimetableExamDedup.upsertCourse(listOf(exactExam), calCandidate, "2026-12-31")
        assertEquals(TimetableExamDedup.Action.DUPLICATE, res.action)
        assertEquals("一教 402 座5", res.courses.first().location)
    }

    @Test
    fun regularClassWithSameSubjectIsNotTreatedAsDuplicateOfExam() {
        val regularClass = Course(
            id = "cls_1",
            name = "高等数学",
            teacher = "张老师",
            location = "二教 101",
            day = 1,
            startPeriod = 1,
            endPeriod = 2,
            weeks = (1..18).toSet(),
        )
        val exam = Course(
            id = "exam_1",
            name = "【考试】高等数学",
            teacher = "期末考试",
            location = "二教 201 座12",
            day = 1,
            startPeriod = 1,
            endPeriod = 2,
            weeks = setOf(18),
            color = 13,
            note = "考试时间 2026-12-28(08:00-10:00)",
        )
        assertFalse(TimetableExamDedup.isExamCourse(regularClass))
        assertTrue(TimetableExamDedup.isExamCourse(exam))

        val res = TimetableExamDedup.upsertCourse(listOf(regularClass), exam, "2026-12-28")
        assertEquals(TimetableExamDedup.Action.ADDED, res.action)
        assertEquals(2, res.courses.size)
    }

    @Test
    fun sameSubjectExamOnDifferentDatesAreBothKept() {
        val midterm = Course(
            id = "exam_mid",
            name = "【考试】高等数学",
            teacher = "期中考试",
            location = "二教 201",
            day = 1,
            startPeriod = 1,
            endPeriod = 2,
            weeks = setOf(9),
            color = 13,
            note = "考试时间 2026-10-26(08:00-10:00)",
        )
        val finalExam = Course(
            id = "exam_fin",
            name = "【考试】高等数学",
            teacher = "期末考试",
            location = "二教 305",
            day = 1,
            startPeriod = 1,
            endPeriod = 2,
            weeks = setOf(18),
            color = 13,
            note = "考试时间 2026-12-28(08:00-10:00)",
        )
        val res = TimetableExamDedup.upsertCourse(listOf(midterm), finalExam, "2026-12-28")
        assertEquals(TimetableExamDedup.Action.ADDED, res.action)
        assertEquals(2, res.courses.size)
    }
}
