package cn.smykzy.xyfw.data.local

import cn.smykzy.xyfw.data.model.CachedSchedule
import cn.smykzy.xyfw.data.model.CourseBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleTransferTest {

    private val sampleCourse = CourseBlock(
        name = "英语1",
        place = "职-教学楼B楼305",
        teacher = "林为香外聘",
        campus = "生态新城园区",
        dayOfWeek = 1,
        startPeriod = 1,
        endPeriod = 2,
        weeks = listOf(5, 6, 7, 8),
        weeksText = "5-8周",
        className = "26机械2班",
    )

    @Test
    fun `标准格式文件里的学生信息要一起读出来`() {
        val text = javaClass.getResource("/schedule-with-student.json")!!.readText(Charsets.UTF_8)
        val schedule = ScheduleTransfer.decode(text).getOrThrow()
        assertEquals("陈欣怡", schedule.student.name)
        assertEquals("261060223", schedule.student.studentId)
        assertEquals("26机械2班", schedule.student.className)
        assertEquals("工程学院", schedule.student.department)
        assertEquals(1, schedule.courses.size)
        assertEquals("英语1", schedule.courses.first().name)
    }

    @Test
    fun `导出仍然不写学生信息，回读时为空`() {
        val text = ScheduleTransfer.encode(
            CachedSchedule(xnm = 2026, term = 1, courses = listOf(sampleCourse)),
        )
        assertFalse("导出文件里不应出现 student 字段", text.contains("student"))
        val back = ScheduleTransfer.decode(text).getOrThrow()
        assertTrue(back.student.name.isBlank())
        assertEquals(1, back.courses.size)
    }
}
