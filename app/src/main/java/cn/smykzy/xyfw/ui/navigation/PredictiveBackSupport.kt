package cn.smykzy.xyfw.ui.navigation

import android.os.Build

/**
 * 预测性返回（手势拖动途中预览上一页、可取消）依赖系统的 [android.window.OnBackAnimationCallback]，
 * 该 API 从 Android 14（API 34）才有。Android 13 只能收到「返回已完成」，拿不到拖动进度；
 * Android 12 及以下系统只会直接抛回一次 back，没有任何预览事件。
 * 所以在旧系统上这个开关必须置灰，否则打开后只会「啪」地直接返回，看着像坏了。
 */
object PredictiveBackSupport {
    val supported: Boolean get() = Build.VERSION.SDK_INT >= 34

    val unsupportedReason: String
        get() = "当前系统（Android ${Build.VERSION.RELEASE}）不支持预测性返回，需 Android 14 及以上"
}
