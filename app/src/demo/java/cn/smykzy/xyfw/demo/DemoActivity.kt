package cn.smykzy.xyfw.demo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import cn.smykzy.xyfw.TimetableApp
import cn.smykzy.xyfw.data.TermCalculator
import cn.smykzy.xyfw.data.local.DEFAULT_BASE_URL
import cn.smykzy.xyfw.data.model.*
import cn.smykzy.xyfw.ui.*
import cn.smykzy.xyfw.ui.login.LoginScreen
import cn.smykzy.xyfw.ui.theme.TimetableTheme
import cn.smykzy.xyfw.ui.welcome.WelcomeScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Only compiled into the offline .demo app. Uses the production screens with fictional state. */
class DemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch {
            val container = (application as TimetableApp).container
            val term = TermCalculator.autoTerm()
            val start = TermCalculator.today().minusWeeks(6).with(java.time.DayOfWeek.MONDAY)
            val courses = DemoFixtures.courses
            val now = System.currentTimeMillis()
            withContext(Dispatchers.IO) {
                container.settings.setAutoSync(false)
                container.settings.saveCredentials("DEMO-STUDENT", null, DEFAULT_BASE_URL, false)
                container.settings.completeWelcome()
                container.settings.setTermStartEpochDay(start.toEpochDay(), term)
                container.settings.setLastSync(term.xnm, term.term, now)
                container.settings.setTermWeeks(18)
                container.cache.save(CachedSchedule(term.xnm, term.term, now,
                    StudentInfo("演示同学", "DEMO-STUDENT", "24计算机科学与技术1班",
                        "电子信息与人工智能学院", "计算机科学与技术", "2026"), courses))
                container.changes.save(listOf(
                    CourseChange(ChangeType.CHANGED, "数据结构", "本周四 3–5 节 · 明科楼 512 → 周五 3–4 节", now),
                    CourseChange(ChangeType.ADDED, "中国传统文化", "周四 8–9 节 · 图书馆 报告厅", now),
                ))
                container.settings.setCourseMeta("数据结构", CourseMeta(CourseType.MAJOR, 6.0, true))
                container.settings.setCourseMeta("高等数学（上）", CourseMeta(CourseType.MAJOR, 6.0, true))
                container.settings.setCourseMeta("程序设计基础实验", CourseMeta(CourseType.EXP, 2.0))
                container.settings.setCourseMeta("大学体育（三）", CourseMeta(CourseType.PUB, 1.0))
                container.settings.setTuitionFee(4600)
                container.settings.setBusyBlocks(listOf(
                    BusyBlock(1, "班级例会", 9, 1280, 1350),
                    BusyBlock(3, "程序设计竞赛集训", 10, 1140, 1290),
                ))
                // 学习通通知样例：待办 / 课表异动 / 原文三层都有内容可看。
                // 直接写 store 而不改仓库：release 变体里不存在任何 demo 注入入口。
                val notices = DemoFixtures.notices(now)
                cn.smykzy.xyfw.data.xuexitong.XuexitongStore(this@DemoActivity).apply {
                    saveLogin("DEMO-STUDENT", "", "[]")
                    saveNotices(notices)
                    setLastFetchAt(now - 3 * 60_000L)
                    setBaselineDone()
                }
                // 课程笔记：作业 / 笔记 / 考点三类各一条，含两条提醒。
                // 先清空再写，否则每次启动都会多出一批新 UUID 的重复笔记。
                container.notes.all().forEach { container.notes.delete(it.id) }
                DemoFixtures.notes(TermCalculator.today(), now).forEach { container.notes.upsert(it) }
            }
            val provider = ViewModelProvider(this@DemoActivity)
            val main = provider[MainViewModel::class.java]
            main.state.first { it.bootstrapped }
            val screen = intent.getStringExtra("screen").orEmpty()
            main.setTab(
                when (screen) {
                    "service" -> 1
                    "profile" -> 2
                    else -> 0
                }
            )
            if (screen == "welcome") {
                container.settings.restartWelcome()
                container.settings.setWelcomeStep(intent.getIntExtra("step", 0))
                val settings = container.settings.first()
                setState(main, main.state.value.copy(settings = settings))
            }
            setContent {
                TimetableTheme {
                    when (screen) {
                        "welcome" -> WelcomeScreen(main)
                        "login" -> LoginScreen(main)
                        else -> MainScaffold(main)
                    }
                }
            }
        }
    }

    // Fixture injection lives exclusively in this build type; release contains no demo hooks.
    @Suppress("UNCHECKED_CAST")
    private fun <T> setState(model: Any, value: T) {
        val field = model.javaClass.getDeclaredField("_state").apply { isAccessible = true }
        (field.get(model) as MutableStateFlow<T>).value = value
    }
}
