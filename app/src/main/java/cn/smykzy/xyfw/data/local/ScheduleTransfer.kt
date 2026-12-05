package cn.smykzy.xyfw.data.local

import cn.smykzy.xyfw.data.model.CachedSchedule
import cn.smykzy.xyfw.data.model.CourseBlock
import cn.smykzy.xyfw.data.model.StudentInfo
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 课表文件的导出 / 导入。
 *
 * 导出的文件只装课表：学期、抓取时间、课程列表。姓名 / 学号 / 学院 / 专业等个人信息
 * 一个字段都不写，导出的文件可以直接发给别人。
 *
 * 导入则宽容一些：文件里若带了学生信息（旧版备份、别人手工整理的文件），
 * 一并读出来交给上层使用；没带就留空，由上层沿用本机当前登录的学生。
 *
 * 外层 format/version 方便以后升级；导入还兼容旧备份（裸 CachedSchedule、带 student 的旧格式）。
 */
object ScheduleTransfer {

    private const val FORMAT = "smykzy.schedule"
    private const val VERSION = 1

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** 导出用的课表体，故意不含 student */
    @Serializable
    private data class ExportBody(
        val xnm: Int = 0,
        val term: Int = 1,
        val fetchedAt: Long = 0L,
        val courses: List<CourseBlock> = emptyList(),
    )

    /** 导入用的课表体：兼容旧版把 student 写在 schedule 里的文件（1.2.2x 之前导出的就是这种） */
    @Serializable
    private data class ImportBody(
        val xnm: Int = 0,
        val term: Int = 1,
        val fetchedAt: Long = 0L,
        val student: StudentInfo = StudentInfo(),
        val courses: List<CourseBlock> = emptyList(),
    )

    @Serializable
    private data class ExportPayload(
        val format: String = FORMAT,
        val version: Int = VERSION,
        val exportedAt: Long = 0L,
        val schedule: ExportBody,
    )

    @Serializable
    private data class ImportPayload(
        val format: String = FORMAT,
        val version: Int = VERSION,
        val exportedAt: Long = 0L,
        val schedule: ImportBody,
    )

    /** 默认文件名：smykzy-schedule-2026-2027-1.json */
    fun fileName(schedule: CachedSchedule?): String {
        if (schedule == null || schedule.xnm <= 0) return "smykzy-schedule.json"
        return "smykzy-schedule-${schedule.xnm}-${schedule.xnm + 1}-${schedule.term}.json"
    }

    /** 导出只带课表，学生姓名 / 学号 / 学院等一律不写进文件 */
    fun encode(schedule: CachedSchedule): String = json.encodeToString(
        ExportPayload.serializer(),
        ExportPayload(
            exportedAt = System.currentTimeMillis(),
            schedule = ExportBody(
                xnm = schedule.xnm,
                term = schedule.term,
                fetchedAt = schedule.fetchedAt,
                courses = schedule.courses,
            ),
        ),
    )

    fun decode(text: String): Result<CachedSchedule> = runCatching {
        val trimmed = text.trim()
        require(trimmed.startsWith("{")) { "不是有效的课表文件" }
        // 文件里若自带学生信息，原样读出来（不含则留空），由上层决定用不用
        var student = StudentInfo()
        val body: ImportBody = runCatching {
            json.decodeFromString(ImportPayload.serializer(), trimmed).schedule
        }.getOrElse {
            // 兼容旧备份：整个文件就是 CachedSchedule（带 student），或直接是课表体
            val cached = runCatching {
                json.decodeFromString(CachedSchedule.serializer(), trimmed)
            }.getOrNull()
            if (cached != null) {
                student = cached.student.normalized()
                ImportBody(cached.xnm, cached.term, cached.fetchedAt, StudentInfo(), cached.courses)
            } else {
                json.decodeFromString(ImportBody.serializer(), trimmed)
            }
        }
        // 标准格式（format=smykzy.schedule）里 student 放在 schedule 内，这里一并取出
        if (student.name.isBlank() && student.studentId.isBlank()) student = body.student.normalized()
        require(body.xnm > 0) { "文件缺少学期信息" }
        val courses = body.courses
            .filter { it.name.isNotBlank() && it.dayOfWeek in 1..7 }
            .map { course ->
                course.copy(
                    weeks = course.weeks.filter { it > 0 }.distinct().sorted(),
                    startPeriod = course.startPeriod.coerceAtLeast(1),
                    endPeriod = course.endPeriod.coerceAtLeast(course.startPeriod),
                )
            }
            .filter { it.weeks.isNotEmpty() }
        require(courses.isNotEmpty()) { "文件里没有可用的课程数据" }
        CachedSchedule(
            xnm = body.xnm,
            term = body.term,
            fetchedAt = body.fetchedAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
            // 文件带学生信息就带上，没带留空，由上层补本机登录的那个
            student = student,
            courses = courses,
        )
    }

    /** 去掉首尾空白，避免 JSON 里夹了空格影响判空 */
    private fun StudentInfo.normalized(): StudentInfo = copy(
        name = name.trim(),
        studentId = studentId.trim(),
        className = className.trim(),
        department = department.trim(),
        major = major.trim(),
        grade = grade.trim(),
    )
}
