package cn.smykzy.xyfw.data.local

import cn.smykzy.xyfw.data.model.CachedSchedule
import cn.smykzy.xyfw.data.model.CourseBlock
import cn.smykzy.xyfw.data.model.StudentInfo
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 课表文件的导出 / 导入。
 *
 * 文件只装课表：学期、抓取时间、课程列表。姓名 / 学号 / 学院 / 专业等个人信息
 * 一个字段都不写，导出的文件可以直接发给别人。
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

    /** 文件里的课表体，故意不含 student */
    @Serializable
    private data class ScheduleBody(
        val xnm: Int = 0,
        val term: Int = 1,
        val fetchedAt: Long = 0L,
        val courses: List<CourseBlock> = emptyList(),
    )

    @Serializable
    private data class Payload(
        val format: String = FORMAT,
        val version: Int = VERSION,
        val exportedAt: Long = 0L,
        val schedule: ScheduleBody,
    )

    /** 默认文件名：smykzy-schedule-2026-2027-1.json */
    fun fileName(schedule: CachedSchedule?): String {
        if (schedule == null || schedule.xnm <= 0) return "smykzy-schedule.json"
        return "smykzy-schedule-${schedule.xnm}-${schedule.xnm + 1}-${schedule.term}.json"
    }

    /** 导出只带课表，学生姓名 / 学号 / 学院等一律不写进文件 */
    fun encode(schedule: CachedSchedule): String = json.encodeToString(
        Payload.serializer(),
        Payload(
            exportedAt = System.currentTimeMillis(),
            schedule = ScheduleBody(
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
        val body: ScheduleBody = runCatching {
            json.decodeFromString(Payload.serializer(), trimmed).schedule
        }.getOrElse {
            // 兼容旧备份：整个文件就是 CachedSchedule（带 student），或直接是课表体
            val cached = runCatching {
                json.decodeFromString(CachedSchedule.serializer(), trimmed)
            }.getOrNull()
            if (cached != null) {
                ScheduleBody(cached.xnm, cached.term, cached.fetchedAt, cached.courses)
            } else {
                json.decodeFromString(ScheduleBody.serializer(), trimmed)
            }
        }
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
            // 身份不进文件，也不从文件里读：导入后仍用本机登录的那个学生
            student = StudentInfo(),
            courses = courses,
        )
    }
}
