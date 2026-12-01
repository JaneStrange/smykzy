package cn.smykzy.xyfw.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 桌面 Widget Provider 基类。
 * 2×2 = 核心信息；4×2 = 核心信息 + 今日课程概览（同一次数据计算，两种版式）。
 */
abstract class BaseWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        refreshInBackground(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle,
    ) {
        refreshInBackground(context)
    }

    override fun onEnabled(context: Context) {
        refreshInBackground(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == WidgetAlarm.ACTION_TICK) {
            refreshInBackground(context)
        } else {
            super.onReceive(context, intent)
        }
    }

    override fun onDisabled(context: Context) {
        WidgetAlarm.cancel(context)
    }

    private fun refreshInBackground(context: Context) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                WidgetUpdater.updateAll(context.applicationContext)
            } finally {
                result.finish()
            }
        }
    }

    companion object {
        /** 当前桌面上是否有任何本 App 的 Widget */
        fun anyBound(context: Context): Boolean =
            listOf(
                Widget2x2Provider::class.java,
                Widget4x2Provider::class.java,
                Widget2x2MiuiProvider::class.java,
                Widget4x2MiuiProvider::class.java,
            ).any { cls ->
                AppWidgetManager.getInstance(context)
                    ?.getAppWidgetIds(ComponentName(context, cls))?.isNotEmpty() == true
            }

        /** 遍历用：普通版 + 小米版（与 false=2×2 / true=4×2 的版式对应） */
        val allProviders: List<Pair<Class<out BaseWidgetProvider>, Boolean>> = listOf(
            Widget2x2Provider::class.java to false,
            Widget4x2Provider::class.java to true,
            Widget2x2MiuiProvider::class.java to false,
            Widget4x2MiuiProvider::class.java to true,
        )
    }
}

/** 2×2：小尺寸核心 Widget */
open class Widget2x2Provider : BaseWidgetProvider()

/** 4×2：信息增强 Widget（核心信息 + 今日课程概览） */
open class Widget4x2Provider : BaseWidgetProvider()

/**
 * 2×2 小米小部件中心专用：manifest 里带 miuiWidget=true，只出现在
 * 小米桌面「添加小部件 → 支持小部件应用」，与普通版共用渲染逻辑。
 */
class Widget2x2MiuiProvider : Widget2x2Provider()

/** 4×2 小米小部件中心专用，同上 */
class Widget4x2MiuiProvider : Widget4x2Provider()
