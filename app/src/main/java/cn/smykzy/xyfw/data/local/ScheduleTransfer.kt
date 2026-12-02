package cn.smykzy.xyfw.data.local

import cn.smykzy.xyfw.data.model.CachedSchedule
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 课表文件的导出 / 导入。
 *
 * 文件就是 [CachedSchedule] 的 JSON，外面套一层 format/version，方便以后升级格式；
 * 也兼容直接给裸 CachedSchedule（旧备份、手写文件）。
 */
object ScheduleTransfer {

    private const val FORMAT = "smykzy.schedule"
    private const val VERSION = 1

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Serializable
    private data class Payload(
        val format: String = FORMAT,
        val version: Int = VERSION,
        val exportedAt: Long = 0L,
        val schedule: CachedSchedule,
    )

    /** 默认文件名：smykzy-schedule-2026-2027-1.json */
    fun fileName(schedule: CachedSchedule?): String {
        if (schedule == null || schedule.xnm <= 0) return "smykzy-schedule.json"
        return "smykzy-schedule-${schedule.xnm}-${schedule.xnm + 1}-${schedule.term}.json"
    }

    fun encode(schedule: CachedSchedule): String = json.encodeToString(
        Payload.serializer(),
        Payload(exportedAt = System.currentTimeMillis(), schedule = schedule),
    )

    fun decode(text: String): Result<CachedSchedule> = runCatching {
        val trimmed = text.trim()
        require(trimmed.startsWith("{")) { "不是有效的课表文件" }
        val schedule = runCatching {
            json.decodeFromString(Payload.serializer(), trimmed).schedule
        }.getOrElse {
            json.decodeFromString(CachedSchedule.serializer(), trimmed)
        }
        require(schedule.xnm > 0) { "文件缺少学期信息" }
        val courses = schedule.courses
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
        schedule.copy(
            fetchedAt = schedule.fetchedAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
            courses = courses,
        )
    }
}
