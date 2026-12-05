package cn.smykzy.xyfw.ui

import android.app.Application
import android.net.Uri
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cn.smykzy.xyfw.TimetableApp
import cn.smykzy.xyfw.SyncScheduler
import cn.smykzy.xyfw.data.ScheduleRepository
import cn.smykzy.xyfw.data.TermCalculator
import cn.smykzy.xyfw.data.TermSpec
import cn.smykzy.xyfw.data.local.AppSettings
import cn.smykzy.xyfw.data.local.ScheduleTransfer
import cn.smykzy.xyfw.data.model.CachedSchedule
import cn.smykzy.xyfw.data.model.PeriodTime
import cn.smykzy.xyfw.data.model.CourseChange
import cn.smykzy.xyfw.widget.WidgetUpdater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

data class MainUiState(
    val bootstrapped: Boolean = false,
    val loggedIn: Boolean = false,
    val selectedTab: Int = 0,
    val settings: AppSettings = AppSettings(),
    /** 当前展示的学期 */
    val term: TermSpec? = null,
    /** 当前展示的周次 */
    val week: Int = 1,
    /** 当前学期的课表缓存 */
    val schedule: CachedSchedule? = null,
    val syncing: Boolean = false,
    val backgroundSyncing: Boolean = false,
    val backgroundSyncError: String? = null,
    val courseChanges: List<CourseChange> = emptyList(),
    val courseChangesLoaded: Boolean = false,
    /** 课程笔记（作业 / 笔记 / 考点），全量常驻：一门课几十条，没必要按需查盘 */
    val courseNotes: List<cn.smykzy.xyfw.data.model.CourseNote> = emptyList(),
    val courseNotesLoaded: Boolean = false,
    val syncMessage: String? = null,
    /** 课表文件导入 / 导出的结果提示（成功或失败），只用于「同步与数据」页 */
    val transferMessage: String? = null,
    val loginBusy: Boolean = false,
    val loginError: String? = null,
    /** 图形验证码弹窗：非空即展示（base64 PNG），用户输入后带着它去登录 */
    val captchaImage: String? = null,
    /** 验证码弹窗内的提示（如「验证码不正确，请重新输入」） */
    val captchaHint: String? = null,
    /** 登录后的首次课表获取：进行中（获取完才进入主界面） */
    val firstFetchActive: Boolean = false,
    /** 首次获取失败（停留进度页，可重试/跳过） */
    val firstFetchFailed: Boolean = false,
    /** 获取过程日志（进度页展示） */
    val fetchLogs: List<String> = emptyList(),
    /** 来自桌面 Widget 深链的课程 stableKey，打开详情后即消费置空 */
    val widgetCourseKey: String? = null,
    /** 点击学习通通知 → 首页自动打开通知中心抽屉 */
    val openNoticesRequested: Boolean = false,
    /** 点击笔记提醒 → 打开对应课程详情（值为课程名） */
    val noteCourseRequested: String? = null,
    val welcomeSaving: Boolean = false,
    val welcomeError: String? = null,
    /** 正在检查更新 */
    val updateChecking: Boolean = false,
    /** 查到新版本且用户没选「不再提示」时才非空：驱动首页弹窗 */
    val updateAvailable: cn.smykzy.xyfw.data.update.UpdateInfo? = null,
    /** 手动检查更新的一次性提示（已是最新 / 检查失败），显示在关于页 */
    val updateHint: String? = null,
    /** 一次性提示是否为错误色 */
    val updateHintError: Boolean = false,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val container get() = (getApplication() as TimetableApp).container

    private val _state = MutableStateFlow(MainUiState())
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    private val today: LocalDate = TermCalculator.today()
    private var manualTermSelection = false

    init {
        bootstrap()
        observeStoredSettings()
        viewModelScope.launch {
            container.backgroundSyncError.collect { error ->
                _state.update { it.copy(backgroundSyncError = error) }
            }
        }
        viewModelScope.launch {
            WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow(SyncScheduler.WORK_NAME).collect { work ->
                _state.update { it.copy(backgroundSyncing = work.any { item -> item.state == WorkInfo.State.RUNNING } && it.settings.autoSync && it.loggedIn) }
            }
        }
    }

    /** 观察原有设置与后台同步结果，不创建新的同步任务。 */
    private fun observeStoredSettings() = viewModelScope.launch {
        state.filter { it.bootstrapped }.first()
        container.settings.flow.collect { settings ->
            cn.smykzy.xyfw.ui.theme.ThemePreference.mode =
                cn.smykzy.xyfw.ui.theme.ThemeMode.of(settings.themeMode)
            val previous = _state.value.settings
            val fresh = if (settings.lastSyncAt > 0 && settings.lastSyncAt != previous.lastSyncAt && settings.account == previous.account) {
                withContext(Dispatchers.IO) { container.cache.load() }
            } else null
            _state.update {
                val selectedTerm = it.term
                val freshTerm = fresh?.let { schedule -> TermSpec(schedule.xnm, schedule.term) }
                val adopt = freshTerm != null && (selectedTerm == freshTerm ||
                    (!manualTermSelection && (selectedTerm == null || freshTerm.rank > selectedTerm.rank)))
                val shownTerm = if (adopt) freshTerm else selectedTerm
                it.copy(settings = settings, term = shownTerm,
                    week = freshTerm?.takeIf { adopt }?.let { term ->
                        TermCalculator.weekOf(termStartOf(settings, term), today).coerceIn(1, settings.termWeeks)
                    } ?: it.week,
                    schedule = if (adopt) fresh else it.schedule,
                    syncMessage = if (adopt) null else it.syncMessage)
            }
        }
    }

    fun loadCourseChanges() = viewModelScope.launch {
        val changes = withContext(Dispatchers.IO) { container.changes.load() }
        _state.update { it.copy(courseChanges = changes, courseChangesLoaded = true) }
    }

    fun loadCourseNotes() = viewModelScope.launch {
        val notes = withContext(Dispatchers.IO) { container.notes.all() }
        _state.update { it.copy(courseNotes = notes, courseNotesLoaded = true) }
    }

    /** 新增或覆盖一条课程笔记。 */
    fun saveCourseNote(note: cn.smykzy.xyfw.data.model.CourseNote) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            container.notes.upsert(note)
            // 提醒落库后立刻重排闹钟，否则设了提醒也不会响
            cn.smykzy.xyfw.notify.NoteReminders.reschedule(getApplication())
        }
        loadCourseNotes()
    }

    fun deleteCourseNote(id: String) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            container.notes.delete(id)
            cn.smykzy.xyfw.notify.NoteReminders.reschedule(getApplication())
        }
        loadCourseNotes()
    }

    fun setCourseNoteDone(id: String, done: Boolean) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            container.notes.setDone(id, done)
            // 已完成的提醒要撤掉，未完成的要重新排队
            cn.smykzy.xyfw.notify.NoteReminders.reschedule(getApplication())
        }
        loadCourseNotes()
    }

    /** 把相册选中的图片复制进私有目录，返回落盘后的绝对路径。 */
    suspend fun importNoteImage(bytes: ByteArray): String? =
        withContext(Dispatchers.IO) { container.notes.addImageBytes(bytes) }

    private fun bootstrap() = viewModelScope.launch {
        var s = container.settings.first()
        // 旧系统（Android 13 及以下）拿不到手势拖动进度，开关开着只会直接返回，统一关掉
        if (s.predictiveBack && !cn.smykzy.xyfw.ui.navigation.PredictiveBackSupport.supported) {
            container.settings.setPredictiveBack(false)
            s = container.settings.first()
        }
        val cached = withContext(Dispatchers.IO) { container.cache.load() }
        if (!s.welcomeInitialized) {
            container.settings.initializeWelcome(s.account.isNotBlank() || cached != null)
            s = container.settings.first()
        }
        val calendarTerm = TermCalculator.autoTerm(today)
        val currentCache = container.cache.load(calendarTerm)
        // Keep showing the last good semester until the new one has actual courses.
        val schedule = listOfNotNull(currentCache?.takeIf { it.courses.isNotEmpty() }, cached)
            .maxWithOrNull(compareBy { schedule: CachedSchedule -> TermSpec(schedule.xnm, schedule.term).rank })
        val term = schedule?.let { TermSpec(it.xnm, it.term) } ?: calendarTerm
        _state.update {
            it.copy(
                bootstrapped = true,
                loggedIn = s.account.isNotBlank(),
                settings = s,
                term = term,
                week = TermCalculator.weekOf(termStartOf(s, term), today).coerceIn(1, s.termWeeks),
                schedule = schedule,
            )
        }
        if (s.account.isNotBlank() && !s.offlineMode) {
            SyncScheduler.ensure(getApplication())
            if (s.autoSync) sync()
        }
        refreshWidgets()
    }

    /** 课表/设置变化后同步桌面 Widget 显示 */
    private fun refreshWidgets() = WidgetUpdater.requestUpdateAll(getApplication())

    fun setWelcomeStep(step: Int) = viewModelScope.launch {
        try {
            container.settings.setWelcomeStep(step)
            _state.update { it.copy(welcomeError = null) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { _state.update { it.copy(welcomeError = "引导进度保存失败，请重试") } }
    }

    fun finishWelcome() {
        if (_state.value.welcomeSaving) return
        _state.update { it.copy(welcomeSaving = true, welcomeError = null) }
        viewModelScope.launch {
            try {
                container.settings.completeWelcome()
                val settings = container.settings.first()
                _state.update { it.copy(settings = settings, selectedTab = 0) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { _state.update { it.copy(welcomeError = "设置完成状态保存失败，请重试") } }
            finally { _state.update { it.copy(welcomeSaving = false) } }
        }
    }

    fun reopenWelcome() = viewModelScope.launch {
        container.settings.restartWelcome()
        val settings = container.settings.first()
        _state.update { it.copy(settings = settings, welcomeError = null) }
    }

    fun termStartOf(s: AppSettings, term: TermSpec): LocalDate =
        s.termStartFor(term)

    // ------------------------------------------------------------ 登录/登出

    private data class PendingLogin(
        val account: String,
        val password: String,
        val remember: Boolean,
    )

    /** 登录到一半（等用户填验证码）时暂存的凭据，不写进任何持久化存储 */
    private var pendingLogin: PendingLogin? = null

    fun login(account: String, password: String, remember: Boolean) {
        if (_state.value.loginBusy || _state.value.firstFetchActive || _state.value.syncing) return
        if (account.isBlank() || password.isBlank()) {
            _state.update { it.copy(loginError = "请输入学号和密码") }
            return
        }
        // 离线体验账号：直接进本地模式，绝不请求教务系统
        if (isOfflineCredential(account, password)) {
            pendingLogin = null
            viewModelScope.launch { enterOfflineMode() }
            return
        }
        val pending = PendingLogin(account, password, remember)
        pendingLogin = pending
        _state.update { it.copy(loginBusy = true, loginError = null, captchaHint = null) }
        viewModelScope.launch {
            // 教务登录页现在强制图形验证码：先取一张，让用户输入后再带着 yzm 登录
            when (val captcha = container.repository.requestCaptcha(account, password)) {
                is ScheduleRepository.CaptchaOutcome.Image -> _state.update {
                    it.copy(loginBusy = false, captchaImage = captcha.png, captchaHint = null)
                }
                ScheduleRepository.CaptchaOutcome.Unavailable -> startLogin(pending, null)
                is ScheduleRepository.CaptchaOutcome.Failed -> _state.update {
                    it.copy(loginBusy = false, loginError = captcha.message)
                }
            }
        }
    }

    /** 用户在验证码弹窗里填好后提交 */
    fun submitCaptcha(code: String) {
        val pending = pendingLogin ?: return
        if (code.isBlank()) {
            _state.update { it.copy(captchaHint = "请输入验证码") }
            return
        }
        if (_state.value.loginBusy) return
        _state.update {
            it.copy(loginBusy = true, captchaImage = null, captchaHint = null, loginError = null)
        }
        viewModelScope.launch { startLogin(pending, code.trim()) }
    }

    /** 换一张验证码图片 */
    fun refreshCaptcha() {
        val pending = pendingLogin ?: return
        if (_state.value.loginBusy) return
        _state.update { it.copy(loginBusy = true, captchaHint = null, loginError = null) }
        viewModelScope.launch {
            when (val captcha = container.repository.requestCaptcha(pending.account, pending.password)) {
                is ScheduleRepository.CaptchaOutcome.Image -> _state.update {
                    it.copy(loginBusy = false, captchaImage = captcha.png, captchaHint = null)
                }
                ScheduleRepository.CaptchaOutcome.Unavailable -> startLogin(pending, null)
                is ScheduleRepository.CaptchaOutcome.Failed -> _state.update {
                    it.copy(loginBusy = false, loginError = captcha.message)
                }
            }
        }
    }

    /** 关掉验证码弹窗，留在登录页 */
    fun cancelCaptcha() {
        pendingLogin = null
        _state.update { it.copy(loginBusy = false, captchaImage = null, captchaHint = null) }
    }

    private suspend fun startLogin(pending: PendingLogin, captcha: String?) {
        container.settings.saveCredentials(
            pending.account, pending.password.takeIf { pending.remember }, pending.remember,
        )
        container.cache.clear()
        val s = container.settings.first()
        val term = TermCalculator.autoTerm(today)
        _state.update {
            it.copy(
                loggedIn = true, loginBusy = false,
                captchaImage = null, captchaHint = null,
                settings = s, term = term,
                week = TermCalculator.weekOf(termStartOf(s, term), today),
                firstFetchActive = true, firstFetchFailed = false, fetchLogs = emptyList(),
            )
        }
        SyncScheduler.ensure(getApplication())
        logTo("连接教务系统，登录账号…")
        // 自动模式（requested=null）：仓库内部按时间定位学期、逐候选回退，并附带校历抓取
        // forceLogin：手动登录必须真的用这次填的密码验证一遍，不能复用旧会话
        val outcome = doSync(null, captcha, forceLogin = true) { msg -> logTo(msg) }
        if (outcome is ScheduleRepository.SyncOutcome.Failure) {
            logTo("获取失败：${outcome.message}")
            when {
                outcome.captchaFailed -> {
                    // 只是验证码不对：不清凭据，换一张图让用户重填
                    container.cache.clear()
                    val next = container.repository.requestCaptcha(pending.account, pending.password)
                    _state.update {
                        it.copy(
                            loggedIn = false, loginBusy = false,
                            firstFetchActive = false, firstFetchFailed = false,
                            fetchLogs = emptyList(), schedule = null,
                            captchaImage = (next as? ScheduleRepository.CaptchaOutcome.Image)?.png,
                            // 提示用教务返回的原话
                            captchaHint = outcome.message,
                            loginError = (next as? ScheduleRepository.CaptchaOutcome.Failed)?.message,
                        )
                    }
                }
                outcome.authFailed -> {
                    // 密码不对就不能进系统：清掉本地凭据、旧会话与课表缓存，退回登录页重填
                    val rejectedAccount = pending.account
                    pendingLogin = null
                    withContext(Dispatchers.IO) { container.repository.clearSession(rejectedAccount) }
                    runCatching { container.settings.logout() }
                    container.cache.clear()
                    reloadSettings()
                    _state.update {
                        it.copy(
                            loggedIn = false, loginBusy = false,
                            firstFetchActive = false, firstFetchFailed = false,
                            fetchLogs = emptyList(), schedule = null,
                            captchaImage = null, captchaHint = null,
                            loginError = outcome.message,
                            // 学号留在输入框里，方便直接改密码重试（密码不保留）
                            settings = it.settings.copy(account = rejectedAccount),
                        )
                    }
                }
                else -> _state.update {
                    it.copy(firstFetchActive = false, firstFetchFailed = true, loginError = outcome.message)
                }
            }
        } else {
            pendingLogin = null
            // 校历开学日期可能在本次同步中自动填入，重算当前周
            reloadSettings()
            jumpToday()
            _state.update { it.copy(firstFetchActive = false, firstFetchFailed = false, loginError = null) }
        }
        refreshWidgets()
    }

    /** 首次获取失败后重试 */
    fun retryFirstFetch() {
        if (_state.value.firstFetchActive) return
        viewModelScope.launch {
            _state.update { it.copy(firstFetchActive = true, firstFetchFailed = false, fetchLogs = emptyList()) }
            logTo("连接教务系统，登录账号…")
            // 自动模式：附带校历抓取（同首次登录）
            val outcome = doSync(null) { msg -> logTo(msg) }
            if (outcome is ScheduleRepository.SyncOutcome.Failure) {
                logTo("获取失败：${outcome.message}")
                if (outcome.captchaFailed || outcome.message.contains("要求输入验证码")) {
                    // 需要重新输验证码：这条链路拿不到图，直接回登录页重来
                    _state.update {
                        it.copy(
                            loggedIn = false, loginBusy = false,
                            firstFetchActive = false, firstFetchFailed = false,
                            fetchLogs = emptyList(), loginError = outcome.message,
                        )
                    }
                } else if (outcome.authFailed) {
                    // 密码不对就不能进系统：清掉本地凭据与课表缓存，退回登录页重填
                    runCatching { container.settings.logout() }
                    container.cache.clear()
                    reloadSettings()
                    _state.update {
                        it.copy(
                            loggedIn = false, loginBusy = false,
                            firstFetchActive = false, firstFetchFailed = false,
                            fetchLogs = emptyList(), schedule = null,
                            loginError = outcome.message,
                        )
                    }
                } else {
                    _state.update { it.copy(firstFetchActive = false, firstFetchFailed = true, loginError = outcome.message) }
                }
            } else {
                // 校历开学日期可能在本次同步中自动填入，重算当前周
                reloadSettings()
                jumpToday()
                _state.update { it.copy(firstFetchActive = false, firstFetchFailed = false, loginError = null) }
            }
            refreshWidgets()
        }
    }

    /** 首次获取失败后跳过（使用本地缓存/空数据进入应用） */
    fun skipFirstFetch() = _state.update { it.copy(firstFetchActive = false, firstFetchFailed = false) }

    private fun logTo(msg: String) =
        _state.update { s -> s.copy(fetchLogs = (s.fetchLogs + msg).takeLast(10)) }

    fun logout() {
        viewModelScope.launch {
            val account = _state.value.settings.account
            container.backgroundSyncError.value = null
            withContext(Dispatchers.IO) { container.repository.clearSession(account) }
            SyncScheduler.cancel(getApplication())
            container.settings.logout()
            container.cache.clear()
            _state.update {
                MainUiState(
                    bootstrapped = true,
                    loggedIn = false,
                    settings = it.settings.copy(account = "", passwordEnc = "", offlineMode = false),
                )
            }
            refreshWidgets()
        }
    }

    // ------------------------------------------------------------ 离线模式

    /** 离线体验账号判定（不区分大小写，密码固定） */
    private fun isOfflineCredential(account: String, password: String): Boolean =
        account.trim().equals(cn.smykzy.xyfw.data.local.OFFLINE_ACCOUNT, ignoreCase = true) &&
            password == cn.smykzy.xyfw.data.local.OFFLINE_PASSWORD

    /**
     * 进入离线模式：不请求教务系统、不需要验证码，自动同步强制关闭，
     * 只展示本地缓存与手动添加的课程。
     */
    private suspend fun enterOfflineMode() {
        _state.update {
            it.copy(loginBusy = true, loginError = null, captchaImage = null, captchaHint = null)
        }
        container.backgroundSyncError.value = null
        SyncScheduler.cancel(getApplication())
        container.settings.enterOfflineMode()
        val s = container.settings.first()
        val term = TermCalculator.autoTerm(today)
        val cached = withContext(Dispatchers.IO) { container.cache.load() }
        _state.update {
            it.copy(
                loggedIn = true, loginBusy = false,
                captchaImage = null, captchaHint = null,
                settings = s, term = term,
                week = TermCalculator.weekOf(termStartOf(s, term), today).coerceIn(1, s.termWeeks),
                schedule = cached,
                firstFetchActive = false, firstFetchFailed = false, fetchLogs = emptyList(),
                syncMessage = "离线模式：未连接教务系统，自动同步已关闭",
            )
        }
        refreshWidgets()
    }

    // ------------------------------------------------------------ 课表文件 导出 / 导入

    fun exportFileName(): String = ScheduleTransfer.fileName(_state.value.schedule)

    /** 导出当前课表到用户选定的文件（SAF 带回的 uri），只写文件不做网络请求 */
    fun exportSchedule(uri: Uri) {
        viewModelScope.launch {
            val schedule = _state.value.schedule ?: withContext(Dispatchers.IO) { container.cache.load() }
            if (schedule == null || schedule.courses.isEmpty()) {
                _state.update { it.copy(transferMessage = "还没有可导出的课表，先同步一次") }
                return@launch
            }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = ScheduleTransfer.encode(schedule).toByteArray()
                    val resolver = getApplication<Application>().contentResolver
                    resolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                        ?: error("无法写入所选文件")
                }
            }
            _state.update {
                it.copy(
                    transferMessage = result.fold(
                        { "已导出 ${schedule.courses.size} 门课程" },
                        { e -> "导出失败：" + (e.message ?: "无法写入文件") },
                    ),
                )
            }
        }
    }

    /** 从用户选定的文件恢复课表：写缓存、刷新界面与桌面组件，不触发联网同步 */
    fun importSchedule(uri: Uri) {
        viewModelScope.launch {
            val imported = runCatching {
                withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    val text = resolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                        ?: error("无法读取所选文件")
                    ScheduleTransfer.decode(text).getOrThrow()
                }
            }
            imported.fold(
                onSuccess = { fileSchedule ->
                    // 文件带学生信息就以文件为准（覆盖本机显示的身份）；
                    // 文件没带才沿用本机缓存里的学生
                    val fileStudent = fileSchedule.student
                        .takeIf { it.name.isNotBlank() || it.studentId.isNotBlank() }
                    val localStudent = _state.value.schedule?.student
                        ?.takeIf { it.name.isNotBlank() || it.studentId.isNotBlank() }
                        ?: withContext(Dispatchers.IO) { container.cache.load()?.student }
                            ?.takeIf { it.name.isNotBlank() || it.studentId.isNotBlank() }
                    val schedule = fileSchedule.copy(student = fileStudent ?: localStudent ?: fileSchedule.student)
                    withContext(Dispatchers.IO) { container.cache.save(schedule) }
                    runCatching {
                        container.settings.setLastSync(schedule.xnm, schedule.term, schedule.fetchedAt)
                    }
                    // 离线模式没有教务账号：用文件里的学号顶掉占位账号，个人页/个人信息全部显示文件内的人
                    if (_state.value.settings.offlineMode) {
                        val importedId = fileStudent?.studentId?.takeIf { it.isNotBlank() }
                        if (importedId != null) runCatching { container.settings.setDisplayAccount(importedId) }
                    }
                    // 导入即以文件为准：文件里出现的课，之前的删除记录要清掉，否则删过的课再也导不回来
                    val importedKeys = schedule.courses.map { it.stableKey }.toSet()
                    val deletedBefore = container.settings.first().deletedCourses
                    if (deletedBefore.any { it in importedKeys }) {
                        runCatching { container.settings.setDeletedCourses(deletedBefore - importedKeys) }
                    }
                    val term = TermSpec(schedule.xnm, schedule.term)
                    val latest = container.settings.first()
                    _state.update {
                        it.copy(
                            settings = latest,
                            term = term,
                            week = TermCalculator.weekOf(termStartOf(latest, term), today),
                            schedule = schedule,
                            syncMessage = null,
                            transferMessage = buildString {
                                append("已导入 ${schedule.courses.size} 门课程（${term.label}）")
                                val who = fileStudent?.name?.takeIf { it.isNotBlank() }
                                    ?: fileStudent?.studentId?.takeIf { it.isNotBlank() }
                                if (who != null) append("，含学生信息：$who")
                            },
                        )
                    }
                    refreshWidgets()
                },
                onFailure = { e ->
                    _state.update { it.copy(transferMessage = "导入失败：" + (e.message ?: "文件格式不对")) }
                },
            )
        }
    }

    // ------------------------------------------------------------ 同步

    /** 刷新当前展示的学期课表 */
    fun refresh() {
        sync(_state.value.term)
    }

    fun selectTerm(term: TermSpec) {
        if (term == _state.value.term) return
        manualTermSelection = true
        val s = _state.value.settings
        val cached = container.cache.load(term)
        if (cached == null) {
            // Do not blank a working timetable while an uncached term is loading.
            sync(term)
            return
        }
        _state.update {
            it.copy(
                term = term,
                week = TermCalculator.weekOf(termStartOf(s, term), today),
                schedule = cached,
                syncMessage = null,
            )
        }
        sync(term)
    }

    /** 后台静默同步（定期/手动刷新），无进度页 */
    fun sync(term: TermSpec? = null) = viewModelScope.launch { doSync(term) }

    /** 可等待的同步：供登录后的首次获取 await 使用；onLog 输出阶段日志 */
    private suspend fun doSync(
        term: TermSpec? = null,
        captcha: String? = null,
        forceLogin: Boolean = false,
        onLog: (String) -> Unit = {},
    ): ScheduleRepository.SyncOutcome {
        if (_state.value.syncing) {
            return ScheduleRepository.SyncOutcome.Failure("已有同步任务在进行")
        }
        // 离线模式不碰教务系统：直接回提示，不发任何网络请求
        if (container.settings.first().offlineMode) {
            _state.update { it.copy(syncing = false, syncMessage = "离线模式未连接教务系统，无法同步") }
            return ScheduleRepository.SyncOutcome.Failure("离线模式未连接教务系统")
        }
        _state.update { it.copy(syncing = true, syncMessage = null) }
        val outcome = container.repository.sync(term, onLog, captcha, forceLogin)
        when (outcome) {
            is ScheduleRepository.SyncOutcome.Success -> {
                container.backgroundSyncError.value = null
                val s = container.settings.first()
                val fresh = outcome.schedule
                _state.update {
                    val freshTerm = TermSpec(fresh.xnm, fresh.term)
                    val adopt = term != null || (!manualTermSelection && (it.term == null || freshTerm.rank >= it.term.rank))
                    val show = if (adopt) fresh else it.schedule
                    val shownTerm = if (adopt) freshTerm else it.term
                    it.copy(syncing = false, settings = s, term = shownTerm,
                        week = if (adopt) TermCalculator.weekOf(termStartOf(s, freshTerm), today).coerceIn(1, s.termWeeks) else it.week,
                        schedule = show, syncMessage = null)
                }
                refreshWidgets()
            }
            is ScheduleRepository.SyncOutcome.Failure ->
                _state.update { it.copy(syncing = false, syncMessage = outcome.message) }
        }
        return outcome
    }

    // ------------------------------------------------------------ UI 状态操作

    fun setTab(index: Int) = _state.update { it.copy(selectedTab = index.coerceIn(0, 2)) }

    /** 桌面 Widget 点击课程 → 打开详情 */
    fun openCourseFromWidget(key: String) =
        _state.update { it.copy(widgetCourseKey = key) }

    fun consumeWidgetCourseKey() =
        _state.update { it.copy(widgetCourseKey = null) }

    /** 系统通知点击 → 首页打开学习通通知中心 */
    fun requestOpenNotices() = _state.update { it.copy(selectedTab = 0, openNoticesRequested = true) }

    fun consumeOpenNotices() = _state.update { it.copy(openNoticesRequested = false) }

    /** 笔记提醒通知点击 → 首页打开该课程详情 */
    fun openNotesForCourse(course: String) =
        _state.update { it.copy(selectedTab = 0, noteCourseRequested = course) }

    fun consumeNoteCourseRequest() =
        _state.update { it.copy(noteCourseRequested = null) }

    fun selectWeek(week: Int) =
        _state.update { it.copy(week = week.coerceIn(1, it.settings.termWeeks), syncMessage = null) }

    fun changeWeek(delta: Int) = selectWeek(_state.value.week + delta)

    fun jumpToday() {
        val s = _state.value.settings
        val term = _state.value.term ?: return
        _state.update {
            it.copy(week = TermCalculator.weekOf(termStartOf(s, term), today).coerceIn(1, s.termWeeks))
        }
    }

    fun setAutoSync(value: Boolean) {
        viewModelScope.launch {
            // 离线模式不允许打开自动同步
            val enabled = if (_state.value.settings.offlineMode) false else value
            container.settings.setAutoSync(enabled)
            reloadSettings()
        }
    }

    fun setPredictiveBack(value: Boolean) = viewModelScope.launch {
        container.settings.setPredictiveBack(value)
    }

    fun setThemeMode(mode: cn.smykzy.xyfw.ui.theme.ThemeMode) {
        // 先落内存偏好，界面立即切换；随后写入设置供冷启动读取。
        cn.smykzy.xyfw.ui.theme.ThemePreference.mode = mode
        viewModelScope.launch { container.settings.setThemeMode(mode.stored) }
    }

    fun setTermStartEpochDay(value: Long) {
        viewModelScope.launch {
            val term = _state.value.term ?: TermCalculator.autoTerm()
            container.settings.setTermStartEpochDay(value, term)
            reloadSettings()
            jumpToday()
        }
    }

    fun setPeriodTimes(list: List<PeriodTime>) {
        viewModelScope.launch {
            container.settings.setPeriodTimes(list)
            reloadSettings()
        }
    }

    /** 学期周数（4..30），调整后回到“当前周” */
    fun setTermWeeks(weeks: Int) {
        viewModelScope.launch {
            container.settings.setTermWeeks(weeks)
            reloadSettings()
            jumpToday()
        }
    }

    /** 是否在课表中显示周六周日 */
    fun setShowWeekend(value: Boolean) {
        viewModelScope.launch {
            container.settings.setShowWeekend(value)
            reloadSettings()
        }
    }

    /** 隐藏/恢复一门课（仅本地显示，不影响同步） */
    fun toggleCourseHidden(key: String) {
        viewModelScope.launch {
            val s = container.settings.first()
            val next = if (key in s.hiddenCourses) s.hiddenCourses - key else s.hiddenCourses + key
            container.settings.setHiddenCourses(next)
            reloadSettings()
        }
    }

    /** 删除一门教务课程：课表与桌面组件不再显示，删除后不再回到课表 */
    fun deleteCourse(key: String) {
        viewModelScope.launch {
            val s = container.settings.first()
            container.settings.setDeletedCourses(s.deletedCourses + key)
            if (key in s.hiddenCourses) container.settings.setHiddenCourses(s.hiddenCourses - key)
            reloadSettings()
        }
    }

    /** 统计页：设置课程标签（类型/学分/硬核） */
    fun setCourseMeta(fullName: String, meta: cn.smykzy.xyfw.data.model.CourseMeta) = viewModelScope.launch {
        container.settings.setCourseMeta(fullName, meta)
        reloadSettings()
    }

    /** 统计页：设置总学费（元） */
    fun setTuitionFee(fee: Int) = viewModelScope.launch {
        container.settings.setTuitionFee(fee)
        reloadSettings()
    }

    /** 添加用户手动课程（本地存储，与教务课表合并显示） */
    fun addCustomCourse(c: cn.smykzy.xyfw.data.model.CustomCourse) = viewModelScope.launch {
        container.settings.addCustomCourse(c)
        reloadSettings()
    }

    /** 删除用户手动课程 */
    fun removeCustomCourse(c: cn.smykzy.xyfw.data.model.CustomCourse) = viewModelScope.launch {
        container.settings.removeCustomCourse(c)
        reloadSettings()
    }

    /** 恢复全部被隐藏的课程（删除的课程不在此列） */
    fun restoreHiddenCourses() {
        viewModelScope.launch {
            container.settings.setHiddenCourses(emptySet())
            reloadSettings()
        }
    }

    /** 统计页「空闲时间块分析」：添加每周重复的事务占用 */
    fun addBusyBlock(title: String, dayOfWeek: Int, startMin: Int, endMin: Int) {
        if (title.isBlank() || endMin <= startMin) return
        viewModelScope.launch {
            val s = container.settings.first()
            val nextId = (s.busyBlocks.maxOfOrNull { it.id } ?: 0L) + 1
            val block = cn.smykzy.xyfw.data.model.BusyBlock(
                id = nextId,
                title = title.trim(),
                dayOfWeek = dayOfWeek.coerceIn(1, 7),
                startMin = startMin.coerceIn(0, 24 * 60),
                endMin = endMin.coerceIn(0, 24 * 60),
            )
            container.settings.setBusyBlocks(s.busyBlocks + block)
            reloadSettings()
        }
    }

    /** 统计页「空闲时间块分析」：删除事务占用 */
    fun removeBusyBlock(id: Long) {
        viewModelScope.launch {
            val s = container.settings.first()
            container.settings.setBusyBlocks(s.busyBlocks.filterNot { it.id == id })
            reloadSettings()
        }
    }

    private suspend fun reloadSettings() {
        val s = container.settings.first()
        _state.update { it.copy(settings = s) }
        refreshWidgets()
    }

    // ---------------- 检查更新 ----------------

    /**
     * 检查 GitHub 上是否有更新的 Release。
     *
     * @param manual 手动点「检查更新」：结果要回显（已是最新 / 失败）；
     * 自动检查只在后台默默失败（断网、被墙、GitHub 抽风时弹错误框只会吓人）。
     */
    fun checkUpdate(manual: Boolean = false) {
        if (_state.value.updateChecking) return
        _state.update { it.copy(updateChecking = true, updateHint = if (manual) null else it.updateHint) }
        viewModelScope.launch {
            val current = cn.smykzy.xyfw.BuildConfig.VERSION_NAME
            val checker = cn.smykzy.xyfw.data.update.UpdateChecker(currentVersion = current)
            val result = checker.check()
            val settings = container.settings.first()
            runCatching { container.settings.setLastUpdateCheckAt(System.currentTimeMillis()) }
            val found = result.getOrNull()
            _state.update { st ->
                when {
                    found == null -> {
                        // 手动检查时把真实原因带出来：仓库还没发版 / 私有仓库 / 网络不通，
                        // 用户看到的提示要能指导下一步，而不是一律「检查网络」。
                        val reason = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                        st.copy(
                            updateChecking = false,
                            updateHint = if (manual) reason ?: "检查更新失败，请检查网络后重试" else null,
                            updateHintError = manual,
                        )
                    }
                    !found.newer -> st.copy(
                        updateChecking = false,
                        updateHint = if (manual) "已是最新版本 ${current}" else null,
                        updateHintError = false,
                        updateAvailable = null,
                    )
                    // 用户点过「不再提示这个版本」：安静跳过，不打扰
                    found.version == settings.skippedUpdateVersion -> st.copy(
                        updateChecking = false,
                        updateHint = if (manual) "发现新版本 ${found.version}（已设为不再提示）" else null,
                        updateHintError = false,
                        updateAvailable = null,
                    )
                    else -> st.copy(updateChecking = false, updateHint = null, updateAvailable = found)
                }
            }
        }
    }

    /** 关掉更新弹窗（「以后再说」），不记住任何东西，下次仍会提示 */
    fun dismissUpdatePrompt() = _state.update { it.copy(updateAvailable = null) }

    /** 用户选择「这个版本不再提示」 */
    fun skipUpdateVersion(version: String) {
        _state.update { it.copy(updateAvailable = null) }
        viewModelScope.launch { runCatching { container.settings.skipUpdateVersion(version) } }
    }

    /** 冷启动自动检查：距上次检查超过 12 小时才查，避免每次杀进程回来都打 GitHub */
    fun autoCheckUpdate() {
        viewModelScope.launch {
            val s = container.settings.first()
            val now = System.currentTimeMillis()
            if (now - s.lastUpdateCheckAt < 12 * 60 * 60 * 1000L) return@launch
            checkUpdate(manual = false)
        }
    }
}
