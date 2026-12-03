package cn.smykzy.xyfw.data

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import cn.smykzy.xyfw.data.local.CourseChangeStore
import cn.smykzy.xyfw.data.local.Crypto
import cn.smykzy.xyfw.data.local.ScheduleCache
import cn.smykzy.xyfw.data.local.SettingsStore
import cn.smykzy.xyfw.data.model.ChangeType
import cn.smykzy.xyfw.data.model.CourseChange
import cn.smykzy.xyfw.data.model.CachedSchedule
import cn.smykzy.xyfw.data.model.CourseBlock
import cn.smykzy.xyfw.data.model.StudentInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * 课表仓库：通过 Chaquopy 调用 new-school-sdk（Python）完成
 * 「无验证码登录 → 拉取课表」，解析后写入本地缓存。
 */
class ScheduleRepository(
    private val context: Context,
    private val settings: SettingsStore,
    private val cache: ScheduleCache,
    private val changes: CourseChangeStore,
) {
    private val fetchMutex = Mutex()

    sealed interface SyncOutcome {
        data class Success(val schedule: CachedSchedule) : SyncOutcome
        /** authFailed：账号/密码不被接受，调用方不能当作「暂时失败」放用户进系统 */
        /** captchaFailed：只是验证码输错/过期，重新取一张即可，不能清凭据 */
        data class Failure(
            val message: String,
            val authFailed: Boolean = false,
            val captchaFailed: Boolean = false,
        ) : SyncOutcome
    }

    /** 图形验证码抓取结果 */
    sealed interface CaptchaOutcome {
        /** 拿到验证码图片（base64 PNG），需要用户输入 */
        data class Image(val png: String) : CaptchaOutcome
        /** 教务没有启用验证码：直接按无验证码流程登录 */
        data object Unavailable : CaptchaOutcome
        /** 取验证码失败（网络 / 教务异常），不继续登录 */
        data class Failed(val message: String) : CaptchaOutcome
    }

    /** 判定是否属于账号或密码不被接受（含会话被教务弹回登录页） */
    private fun isAuthFailure(raw: String): Boolean =
        raw.contains("LoginRejected") || raw.contains("AccountError") ||
            raw.contains("账号或密码错误") || raw.contains("用户名或密码") || raw.contains("密码错误") ||
            raw.contains("密码不正确") || raw.contains("该用户不存在") ||
            raw.contains("session 已失效") || raw.contains("session 已过期") || raw.contains("重新登录失败")

    private fun isCaptchaFailure(raw: String): Boolean =
        raw.contains("CaptchaError") || (raw.contains("验证码") && !raw.contains("要求输入验证码"))

    private fun isCaptchaRequired(raw: String): Boolean =
        raw.contains("CaptchaRequired") || raw.contains("要求输入验证码")

    /** Chaquopy 抛上来的异常文本形如「ValueError: xxx」/「LoginRejected: xxx」，去掉类名只留可读信息 */
    private fun cleanPyMessage(raw: String): String =
        raw.trim()
            .replace(Regex("""^[A-Za-z_][A-Za-z0-9_.]*(?:Exception|Error|Rejected|Required):\s*"""), "")
            .trim()

    /**
     * 登录失败时优先展示教务系统返回的原话（#tips / .bg_danger.sl_danger 里的文案），
     * 只有网络、会话这类客户端侧的问题才换成能指导操作的说明。
     */
    private fun errorText(e: Throwable): String {
        val raw = cleanPyMessage(e.message.orEmpty())
        return when {
            raw.isBlank() -> "同步失败，请稍后重试"
            raw.contains("要求输入验证码") ->
                "登录已失效，教务系统现在要求输入验证码，请重新登录"
            // 账号密码 / 验证码类：原样呈现教务的提示，不做二次改写
            raw.contains("验证码") || raw.contains("账号或密码错误") || raw.contains("用户名或密码") ||
                raw.contains("密码错误") || raw.contains("密码不正确") || raw.contains("该用户不存在") ->
                raw
            raw.contains("session 已失效") || raw.contains("session 已过期") || raw.contains("重新登录失败") ->
                "登录已失效，账号或密码可能已变更，请重新输入密码登录"
            raw.contains("连不上教务系统") ->
                "连不上教务系统：校园网可能还没登录认证。请先在浏览器打开一次校园网认证页，" +
                    "或暂时关闭 Wi-Fi 用移动数据后重试"
            raw.contains("Timeout") || raw.contains("timed out") || raw.contains("timeout") ||
                raw.contains("Failed to connect") || raw.contains("Unable to resolve host") ||
                raw.contains("Connection") -> "无法连接教务系统，请检查网络后重试"
            raw.contains("空课表") -> "教务系统没有返回本学期课表，请在教务系统确认本学期已排课"
            else -> raw
        }
    }

    /**
     * 同步课表。onLog：阶段性进度日志（供登录后的获取进度页展示）。
     * 自动模式（requested == null）下会附带抓取教务系统校历，首次自动填入「第一周的第一天」。
     */
    suspend fun sync(
        requested: TermSpec? = null,
        onLog: (String) -> Unit = {},
        captcha: String? = null,
        forceLogin: Boolean = false,
    ): SyncOutcome = withContext(Dispatchers.IO) {
        val s = settings.first()
        if (s.account.isBlank()) return@withContext SyncOutcome.Failure("尚未绑定账号")
        val password = runCatching { Crypto.decrypt(s.passwordEnc) }.getOrNull()
            ?: return@withContext SyncOutcome.Failure("本地密码解密失败，请重新登录")

        onLog("启动获取引擎…")
        ensurePython()
        bindSessionStore()
        val bridge = Python.getInstance().getModule("schedule_bridge")

        // Saved lastXnm is the last *successful* semester, not the current one. A stale
        // value must never redirect automatic sync to a previous semester.
        val calendarTerm = TermCalculator.autoTerm()
        val cachedTerm = cache.load()?.takeIf { it.courses.isNotEmpty() }?.let { TermSpec(it.xnm, it.term) }
        val automaticTerm = TermCalculator.automaticTarget(calendarTerm, cachedTerm)
        val target = requested ?: automaticTerm.also {
            onLog("当前目标为 ${it.xnm}-${it.xnm + 1} 学年第 ${it.term} 学期")
        }
        // An empty/unavailable current term is a failure. Falling back and committing an
        // older term used to replace the only cache and make the current semester blank.
        var lastError = ""
        var authFailed = false
        var captchaFailed = false
        for (candidate in listOf(target)) {
            val wantTermStart = requested == null && candidate == target
            onLog("获取 ${candidate.xnm}-${candidate.xnm + 1} 学年第 ${candidate.term} 学期课表…")
            try {
                val raw = fetchMutex.withLock {
                    bridge.callAttr(
                        "fetch_schedule", s.account, password, candidate.xnm, candidate.term,
                        wantTermStart, captcha.orEmpty(), forceLogin,
                    ).toJava(String::class.java)
                }
                if (raw.isBlank()) throw IllegalStateException("教务系统返回了空课表")
                onLog("解析课程数据…")
                val schedule = parseBridgeJson(raw, s.account, candidate)
                    ?: throw IllegalStateException("课表解析失败")
                if (schedule.courses.isEmpty()) {
                    throw IllegalStateException("该学期暂无课表数据，已保留上次成功获取的课程")
                }

                // 校历开学日期：仅自动模式 + 尚未手动设置过时自动填入「第一周的第一天」
                if (wantTermStart) {
                    val termStartText = runCatching {
                        JSONObject(raw).optString("term_start")
                    }.getOrNull().orEmpty()
                    // 校历文本可能为单数字月/日（如 2026-9-7），分段解析
                    val parts = termStartText.split("-").mapNotNull { it.trim().toIntOrNull() }
                    if (parts.size == 3 && parts.all { it > 0 }) {
                        val day = runCatching {
                            java.time.LocalDate.of(parts[0], parts[1], parts[2]).toEpochDay()
                        }.getOrNull()
                        if (day != null && !s.hasTermStartFor(target)) {
                            settings.setTermStartEpochDay(day, target)
                            onLog("从校历自动填入开学日期 $termStartText")
                        }
                    }
                }

                onLog("检测课程异动并写入缓存…")
                val now = System.currentTimeMillis()
                // 课程异动检测：同一学期且有旧课表时，对比新旧课表记录变化
                val oldCached = cache.load(candidate)
                val detected = if (oldCached != null &&
                    oldCached.xnm == schedule.xnm && oldCached.term == schedule.term &&
                    oldCached.courses.isNotEmpty()
                ) {
                    diffSchedule(oldCached, schedule, now)
                } else {
                    emptyList()
                }
                val isLatest = cache.save(schedule)
                if (isLatest) {
                    changes.save(detected)
                    settings.setLastSync(candidate.xnm, candidate.term, now)
                }
                onLog("完成：共 ${schedule.courses.size} 门课程")
                return@withContext SyncOutcome.Success(schedule)
            } catch (e: Exception) {
                lastError = errorText(e)
                authFailed = isAuthFailure(e.message.orEmpty())
                captchaFailed = isCaptchaFailure(e.message.orEmpty())
                onLog("该学期获取失败：$lastError")
            }
        }
        SyncOutcome.Failure(
            lastError.ifBlank { "同步失败，请稍后重试" },
            authFailed = authFailed,
            captchaFailed = captchaFailed,
        )
    }

    /**
     * 抓一张图形验证码：教务登录页现在强制验证码，不带 yzm 会被判成密码错误。
     * 返回 Image 时由界面弹窗让用户输入，再带着验证码去登录。
     */
    suspend fun requestCaptcha(account: String, password: String): CaptchaOutcome =
        withContext(Dispatchers.IO) {
            if (account.isBlank() || password.isBlank()) return@withContext CaptchaOutcome.Failed("请输入学号和密码")
            bindSessionStore()
            runCatching {
                Python.getInstance().getModule("schedule_bridge")
                    .callAttr("request_captcha", account, password)
                    .toJava(String::class.java)
            }.fold(
                onSuccess = { png ->
                    if (png.isNullOrBlank()) CaptchaOutcome.Unavailable else CaptchaOutcome.Image(png)
                },
                onFailure = { e -> CaptchaOutcome.Failed(errorText(e)) },
            )
        }

    /** 退出登录：把 Python 侧的会话与落盘 cookie 一起清掉，避免旧会话被下次登录复用 */
    fun clearSession(account: String) {
        if (account.isBlank()) return
        runCatching {
            bindSessionStore()
            Python.getInstance().getModule("schedule_bridge").callAttr("clear_session", account)
        }
    }

    /** 让 Python 侧的会话 cookie 落到 App 私有目录，冷启动可复用，避免每次都弹验证码 */
    private fun bindSessionStore() {
        ensurePython()
        runCatching {
            val dir = context.filesDir.absolutePath + "/schedule_session.json"
            Python.getInstance().getModule("schedule_bridge").callAttr("set_session_store", dir)
        }
    }

    /** 会话校验：直接尝试一次课表同步即可（登录包含在同步流程内） */
    private val pyLock = Any()

    private fun ensurePython() {
        if (Python.isStarted()) return
        // Widget 刷新与 App 同步可能并发到达，Chaquopy 双重 start 会抛 IllegalStateException
        synchronized(pyLock) {
            if (!Python.isStarted()) Python.start(AndroidPlatform(context))
        }
    }

    /**
     * SDK 归一化字段：course/place/teacher/campus/weeks_text/week_day/section/weeks_arr
     */
    private fun parseBridgeJson(raw: String, account: String, term: TermSpec): CachedSchedule? {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val items = root.optJSONArray("courses") ?: JSONArray()
        val courses = buildList {
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val name = item.optString("course").ifBlank { continue }
                val day = item.optString("week_day").toIntOrNull() ?: item.optInt("week_day", -1)
                if (day !in 1..7) continue
                val weeksArr = item.optJSONArray("weeks_arr") ?: JSONArray()
                val weeks = buildList {
                    for (w in 0 until weeksArr.length()) add(weeksArr.optInt(w))
                }.filter { it > 0 }
                if (weeks.isEmpty()) continue
                val (start, end) = parseSection(item.optString("section").ifBlank { "1" })
                add(
                    CourseBlock(
                        name = name,
                        place = item.optString("place"),
                        teacher = item.optString("teacher"),
                        campus = item.optString("campus"),
                        dayOfWeek = day,
                        startPeriod = start,
                        endPeriod = end,
                        weeks = weeks,
                        weeksText = item.optString("weeks_text"),
                    )
                )
            }
        }.let { blocks ->
            // 同课程同时段条目合并周次
            val merged = LinkedHashMap<String, CourseBlock>()
            for (b in blocks) {
                val key = "${b.name}|${b.dayOfWeek}|${b.startPeriod}|${b.endPeriod}|${b.place}|${b.teacher}"
                val prev = merged[key]
                merged[key] = if (prev == null) b else prev.copy(
                    weeks = (prev.weeks + b.weeks).distinct().sorted(),
                )
            }
            merged.values.sortedWith(compareBy({ it.dayOfWeek }, { it.startPeriod }))
        }

        val student = StudentInfo(
            name = root.optString("name").ifBlank { root.optString("username") },
            studentId = account,
            className = root.optString("class_name"),
            department = root.optString("department"),
            major = root.optString("major"),
            grade = root.optString("grade"),
        )
        return CachedSchedule(
            xnm = term.xnm,
            term = term.term,
            fetchedAt = System.currentTimeMillis(),
            student = student,
            courses = courses,
        )
    }

    /** 课程异动对比：按课名匹配，检测 新增 / 取消 / 调整（上课时间或教室变化） */
    private fun diffSchedule(old: CachedSchedule, new: CachedSchedule, now: Long): List<CourseChange> {
        fun key(c: CourseBlock) = Triple(c.dayOfWeek, c.startPeriod, c.endPeriod)
        val oldByName = old.courses.groupBy { it.name }
        val newByName = new.courses.groupBy { it.name }
        val out = mutableListOf<CourseChange>()
        fun dowName(d: Int) = "周${"一二三四五六日"[d - 1]}"
        fun CourseBlock.slotDesc() = "${dowName(dayOfWeek)} $startPeriod-${endPeriod}节 · ${place.ifBlank { "待定" }}"

        for ((name, newList) in newByName) {
            val oldList = oldByName[name]
            when {
                oldList == null -> out += CourseChange(
                    type = ChangeType.ADDED, course = name,
                    detail = "新增 ${newList.minByOrNull { it.startPeriod }!!.slotDesc()}",
                    detectedAt = now,
                )
                oldList.map { key(it) to it.place }.toSet() !=
                    newList.map { key(it) to it.place }.toSet() -> {
                    val o = oldList.minByOrNull { it.startPeriod }!!
                    val n = newList.minByOrNull { it.startPeriod }!!
                    out += CourseChange(
                        type = ChangeType.CHANGED, course = name,
                        detail = "${o.slotDesc()} → ${n.slotDesc()}",
                        detectedAt = now,
                    )
                }
            }
        }
        for ((name, oldList) in oldByName) {
            if (name !in newByName) {
                out += CourseChange(
                    type = ChangeType.REMOVED, course = name,
                    detail = "取消 ${oldList.minByOrNull { it.startPeriod }!!.slotDesc()}",
                    detectedAt = now,
                )
            }
        }
        // 排序：调整 > 新增 > 取消，同类按课名
        val order = mapOf(ChangeType.CHANGED to 0, ChangeType.ADDED to 1, ChangeType.REMOVED to 2)
        return out.sortedWith(compareBy({ order[it.type] ?: 3 }, { it.course }))
    }

    /** "1-2" → (1,2)；"3" → (3,3)；"1-2,5-6" 取第一段 */
    private fun parseSection(section: String): Pair<Int, Int> {
        val first = section.split(",", "，").firstOrNull { it.isNotBlank() } ?: "1"
        val nums = Regex("""\d+""").findAll(first).toList()
        return when {
            nums.isEmpty() -> 1 to 1
            nums.size == 1 -> {
                val v = nums[0].value.toIntOrNull() ?: 1
                v to v
            }
            else -> {
                val a = nums[0].value.toIntOrNull() ?: 1
                val b = nums[1].value.toIntOrNull() ?: a
                minOf(a, b) to maxOf(a, b)
            }
        }
    }
}

