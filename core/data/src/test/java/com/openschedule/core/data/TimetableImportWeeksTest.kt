package com.openschedule.core.data

import com.openschedule.core.model.Course
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableImportWeeksTest {

    @Test
    fun oneClickImportDefaultsToAtLeast20WeeksEvenWhenCoursesEndAt16() {
        val courses = listOf(
            Course(
                id = "c1",
                name = "高等数学",
                day = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
            ),
            Course(
                id = "c2",
                name = "大学英语",
                day = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = (1..14).toSet(),
            ),
        )
        assertEquals(20, CampusAccountStore.resolveImportedTotalWeeks(courses))
    }

    @Test
    fun oneClickImportPreservesWeeksBeyond20UpTo30() {
        val courses = listOf(
            Course(
                id = "c1",
                name = "暑期实践",
                day = 2,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..22).toSet(),
            ),
        )
        assertEquals(22, CampusAccountStore.resolveImportedTotalWeeks(courses))
    }

    @Test
    fun webScheduleParserAlsoRetains20WeeksForExamWeeks() {
        val html = """
            <html><body><table id="kbtable">
              <tr><th>节次</th><th>星期一</th><th>星期二</th><th>星期三</th><th>星期四</th><th>星期五</th></tr>
              <tr>
                <td>1-2节</td>
                <td><div class="kbcontent1">高等数学<br>张老师<br>一综A101<br>1-16周</div></td>
                <td></td><td></td><td></td><td></td>
              </tr>
            </table></body></html>
        """.trimIndent()
        val parsed = WebScheduleParser.parsePages(listOf(html), fallbackName = "测试课表")
        assertTrue(parsed.isSuccess)
        assertEquals(20, parsed.getOrThrow().timetable.totalWeeks)
    }
}
