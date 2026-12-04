package cn.smykzy.xyfw.ui.profile

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel as composeViewModel
import cn.smykzy.xyfw.SyncScheduler
import cn.smykzy.xyfw.data.TermCalculator
import cn.smykzy.xyfw.ui.MainViewModel
import cn.smykzy.xyfw.ui.discover.DiscoverScreen
import cn.smykzy.xyfw.ui.xuexitong.XuexitongAccountPage
import cn.smykzy.xyfw.ui.xuexitong.XuexitongViewModel
import cn.smykzy.xyfw.ui.theme.*
import cn.smykzy.xyfw.ui.navigation.PageStack

@Composable
fun ProfileScreen(
    viewModel: MainViewModel,
    xuexitongModel: XuexitongViewModel,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val xuexitong by xuexitongModel.state.collectAsStateWithLifecycle()
    val infoModel: ProfileInfoViewModel = composeViewModel()
    val context = LocalContext.current
    val pageStateHolder = rememberSaveableStateHolder()
    var stack by rememberSaveable { mutableStateOf(listOf(ProfilePage.HOME.name)) }
    fun go(next: ProfilePage) { stack = pushProfilePage(stack, next) }
    fun back() { stack = popProfilePage(stack) }
    var editor by rememberSaveable { mutableStateOf<String?>(null) }
    var confirm by rememberSaveable { mutableStateOf<String?>(null) }

    // 课表文件：系统文件选择器，不需要存储权限
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? -> uri?.let(viewModel::exportSchedule) }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? -> uri?.let(viewModel::importSchedule) }
    val s = state.settings
    val student = state.schedule?.student
    val offline = s.offlineMode
    val name = student?.name?.takeIf { it.isNotBlank() }
        ?: if (offline) "离线用户" else s.account.ifBlank { "当前用户" }
    val studentId = student?.studentId?.takeIf { it.isNotBlank() }
        ?: if (offline) "" else s.account
    val term = state.term ?: TermCalculator.autoTerm()
    val start = viewModel.termStartOf(s, term)
    val today = TermCalculator.today()
    val week = TermCalculator.weekOf(start, today)
    val weekText = when {
        today.isBefore(start) -> "尚未开学 · 共 ${s.termWeeks} 周"
        week > s.termWeeks -> "学期已结束 · 共 ${s.termWeeks} 周"
        else -> "当前第 $week 周 · 共 ${s.termWeeks} 周"
    }
    SettingsTheme {
        PageStack(stack, ::back) { key ->
        // 旧版本保存的页面名（如已下线的喝水 / 洗澡账户页）回退到首页，避免恢复状态时崩溃
        val page = ProfilePage.entries.firstOrNull { it.name == key } ?: ProfilePage.HOME
        if (page == ProfilePage.INSIGHTS) DiscoverScreen(viewModel, onBack = ::back)
        else pageStateHolder.SaveableStateProvider(page.name) {
        SettingsPage(page.title, if (page == ProfilePage.HOME) null else ::back) {
            when (page) {
                ProfilePage.HOME -> {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CardWhite)
                        .clickable { go(ProfilePage.ACCOUNT) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        StudentAvatar(name)
                        Column(Modifier.weight(1f)) {
                            Text(name, color = InkDark, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text(if (offline) "离线模式 · 不连接教务系统" else "学号 ${studentId.ifBlank { "暂无信息" }}", color = InkGray, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = InkGray)
                    }
                    SettingsSection("课程与同步") {
                        SettingsItem("课程表设置", Icons.Outlined.CalendarMonth, "学期、上课时间、显示设置", divider = true) { go(ProfilePage.SCHEDULE) }
                        SettingsItem("同步与数据", Icons.Outlined.Sync, "教务同步、自动更新") { go(ProfilePage.SYNC) }
                    }
                    SettingsSection("校园服务") { SettingsItem("学习通账户", Icons.Outlined.Notifications, "作业、签到与课程通知") { go(ProfilePage.XUEXITONG) } }
                    SettingsSection("其他") {
                        SettingsItem("应用设置", Icons.Outlined.Settings, divider = true) { go(ProfilePage.APP) }
                        SettingsItem("关于", Icons.Outlined.Info) { go(ProfilePage.ABOUT) }
                    }
                }
                ProfilePage.ACCOUNT -> {
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        StudentAvatar(name, large = true)
                        Text(name, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = InkDark)
                        Text(if (offline) "离线模式 · 不连接教务系统" else "学号 ${studentId.ifBlank { "暂无信息" }}", color = InkGray, fontSize = 13.sp)
                    }
                    SettingsSection {
                        SettingsItem("个人信息", Icons.Outlined.Person, divider = true) { go(ProfilePage.PERSONAL_INFO) }
                        SettingsItem("教务系统账户", Icons.Outlined.School) { go(ProfilePage.TEACHING_ACCOUNT) }
                    }
                    SettingsSection(danger = true) {
                        SettingsItem("退出当前用户", Icons.AutoMirrored.Outlined.Logout, danger = true,
                            enabled = !state.syncing && !state.backgroundSyncing) { confirm = "user" }
                    }
                    if (state.syncing || state.backgroundSyncing) SettingsHint("正在同步，完成后可退出当前用户")
                }
                ProfilePage.PERSONAL_INFO -> {
                    SettingsSection {
                        SettingsValue("姓名", student?.name.orEmpty()); SettingsValue("学号", studentId)
                        SettingsValue("专业", student?.major.orEmpty()); SettingsValue("年级", student?.grade.orEmpty())
                        SettingsValue("学院", student?.department.orEmpty()); SettingsValue("班级", student?.className.orEmpty())
                    }
                    SettingsHint(if (student == null) "暂无学生信息，完成教务同步后会自动显示" else "个人信息来自教务系统，本页仅展示当前学生身份")
                }
                ProfilePage.TEACHING_ACCOUNT -> {
                    SettingsSection {
                        SettingsValue("账号", if (offline) "离线模式" else maskAccount(s.account))
                        SettingsValue("账户状态", if (offline) "离线（不连接教务）" else if (state.loggedIn) "已绑定" else "未绑定")
                        SettingsValue("同步凭据", if (offline) "不适用" else if (s.passwordEnc.isNotBlank()) "已加密保存" else "未保存，自动同步不可用")
                    }
                    SettingsHint(if (offline) "离线模式不会登录教务系统，退出后可用教务账号重新登录。"
                        else "更换当前用户请返回个人账户退出后重新登录；学习通账户独立保存。")
                }
                ProfilePage.SCHEDULE -> {
                    SettingsSection {
                        SettingsItem("学期设置", Icons.Outlined.CalendarMonth, weekText, divider = true) { go(ProfilePage.TERM) }
                        SettingsItem("上课时间", Icons.Outlined.Schedule, divider = true) { go(ProfilePage.PERIODS) }
                        SettingsSwitchItem("显示周末", Icons.Outlined.DateRange, "在课程表中显示周六 / 周日", s.showWeekend, viewModel::setShowWeekend)
                    }
                    SettingsSection { SettingsItem("管理已添加课程", Icons.AutoMirrored.Outlined.List) { go(ProfilePage.COURSES) } }
                }
                ProfilePage.TERM -> {
                    SettingsSection {
                        SettingsValue("当前学期", term.label)
                        SettingsItem("第一周第一天", Icons.Outlined.Event, value = start.toString(), divider = true) { editor = "date" }
                        SettingsItem("学期周数", Icons.Outlined.DateRange, value = "${s.termWeeks} 周") { editor = "weeks" }
                    }
                    SettingsHint(weekText)
                }
                ProfilePage.PERIODS -> {
                    SettingsSection {
                        s.periodTimes().forEach { SettingsValue("第 ${it.period} 节", "${it.startText()} – ${it.endText()}") }
                        SettingsItem("编辑上课时间", Icons.Outlined.Edit) { editor = "periods" }
                    }
                }
                ProfilePage.COURSES -> CourseManagement(state, viewModel)
                ProfilePage.SYNC -> {
                    SyncSummary(state, viewModel::refresh)
                    SettingsSection("课表文件") {
                        SettingsItem("导出课程表", Icons.Outlined.Upload, "保存为 JSON 文件，不含个人信息，可直接分享", divider = true) {
                            exportLauncher.launch(viewModel.exportFileName())
                        }
                        SettingsItem("导入课程表", Icons.Outlined.Download, "从 JSON 文件恢复，文件带学生信息则一并导入") {
                            importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*"))
                        }
                    }
                    state.transferMessage?.let { SettingsHint(it, error = it.contains("失败") || it.contains("还没有")) }
                    SettingsSection {
                        SettingsSwitchItem("自动更新课程表", Icons.Outlined.Sync,
                            if (s.offlineMode) "离线模式已禁用自动同步"
                            else "启动时自动同步，并每 ${SyncScheduler.PERIOD_HOURS} 小时后台更新",
                            checked = s.autoSync && !s.offlineMode, onChange = viewModel::setAutoSync,
                            enabled = !s.offlineMode, divider = true)
                        SettingsItem("教务同步设置", Icons.Outlined.School, divider = true) { go(ProfilePage.TEACHING_SYNC) }
                        SettingsItem("课程表洞察", Icons.Outlined.Insights, "课程异动 · 课表统计") { go(ProfilePage.INSIGHTS) }
                    }
                }
                ProfilePage.TEACHING_SYNC -> {
                    SettingsSection {
                        SettingsValue("同步账号", if (s.offlineMode) "离线模式（不连接教务）" else maskAccount(s.account))
                        SettingsValue("数据来源", "正方教务系统")
                        SettingsValue("系统地址", "http://smykzy.cn:8003")
                    }
                    if (s.offlineMode) {
                        SettingsHint("当前为离线模式：不登录教务系统，也不自动同步；课程可在首页手动添加，或从课表文件导入。")
                    } else {
                        SettingsHint("同步使用已有教务账户和课表引擎，自动更新频率由现有后台任务管理。")
                        SettingsHint("教务系统地址固定为 smykzy.cn:8003（三明医学科技职业学院正方教务），不可修改。")
                    }
                }
                ProfilePage.XUEXITONG -> XuexitongAccountPage(xuexitong, xuexitongModel)
                ProfilePage.APP -> {
                    SettingsSection {
                        SettingsItem("外观", Icons.Outlined.DarkMode, value = ThemeMode.of(s.themeMode).label,
                            divider = true) { editor = "theme" }
                        SettingsItem("欢迎与初次设置", Icons.Outlined.WavingHand,
                            "账户连接、课表偏好", divider = true, onClick = viewModel::reopenWelcome)
                        SettingsItem("高级设置", Icons.Outlined.Settings) { go(ProfilePage.ADVANCED) }
                    }
                }
                ProfilePage.ADVANCED -> {
                    val predictiveSupported = cn.smykzy.xyfw.ui.navigation.PredictiveBackSupport.supported
                    SettingsSection {
                        SettingsSwitchItem(
                            "预测性返回手势", Icons.Outlined.Swipe,
                            if (predictiveSupported) "返回时随手势预览上一页，可取消返回"
                            else cn.smykzy.xyfw.ui.navigation.PredictiveBackSupport.unsupportedReason,
                            checked = s.predictiveBack && predictiveSupported,
                            onChange = viewModel::setPredictiveBack,
                            enabled = predictiveSupported,
                        )
                    }
                    SettingsHint("教务系统地址固定为 smykzy.cn:8003，不提供修改入口")
                }
                ProfilePage.ABOUT -> AboutPage(
                    openLicenses = { go(ProfilePage.LICENSES) },
                    state = state,
                    onCheckUpdate = { viewModel.checkUpdate(manual = true) },
                    onOpenUpdate = { cn.smykzy.xyfw.ui.update.openUpdatePage(context, it) },
                )
                ProfilePage.LICENSES -> LicensesPage(infoModel)
                ProfilePage.INSIGHTS -> Unit
            }
        }
        }
        }
        ProfileEditors(editor, s, start, viewModel) { editor = null }
        confirm?.let { action ->
            val busy = state.syncing || state.backgroundSyncing
            AlertDialog(onDismissRequest = { confirm = null }, title = { Text("确认退出当前用户？") },
                text = { Text("将清除本机保存的教务账号密码与课表缓存，之后需要重新登录。学习通账户不受影响。") },
                confirmButton = { TextButton(enabled = !busy, onClick = {
                    confirm = null
                    viewModel.logout()
                }) { Text("退出", color = DangerFg) } },
                dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } }, containerColor = CardWhite)
        }
    }
}

