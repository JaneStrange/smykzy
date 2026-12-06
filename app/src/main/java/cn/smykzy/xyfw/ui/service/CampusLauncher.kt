package cn.smykzy.xyfw.ui.service

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore

/**
 * 第三方校园服务的外部入口参数。
 * 目前只做入口跳转，账号与数据仍由各家 App / 小程序自己管理。
 */
internal object CampusApps {
    /** 易校园（浙江云马智慧 / 正元智慧）：校园卡、充值、缴费 */
    const val YI_XIAO_YUAN = "cn.com.yunma.school.app"
    const val YI_XIAO_YUAN_MARKET = "market://details?id=cn.com.yunma.school.app"
    const val YI_XIAO_YUAN_WEB = "https://www.yixiaoyuan.com"

    /** 校趣多（卓智网络）：校园网套餐、流量、报修，主体是微信 / 支付宝小程序 */
    const val XIAO_QU_DUO_WEB = "https://xf.zocedu.com"

    /**
     * 校趣多的 H5 版页面，和小程序同构、浏览器可直接打开（不需要微信授权），
     * 用站内 WebView 承载即可点一下直接进页面。
     */
    const val XIAO_QU_DUO_H5 = "https://xqd.zocedu.com/pages/network/network"

    /** 校趣多的账号密码登录页（独立于微信授权，H5 里可直接登录） */
    const val XIAO_QU_DUO_LOGIN = "https://xqd.zocedu.com/pagesSub/accountLogin/accountLogin"

    /**
     * 驿点餐（新大陆国通星驿「星驿付」智慧点餐，学校食堂包厢团餐用）。
     *
     * 只有微信小程序，没有独立 App。yhk.postar.cn 是星驿付的「驿汇客」商户系统，
     * 根路径和 /h5 都是商家后台登录页，不是顾客点餐页，不能当入口用。
     */
    const val YI_DIAN_CAN_NAME = "驿点餐"

    /**
     * 胖乖生活（杭州企鹅科技）：宿舍热水、直饮水、洗衣机、吹风机，
     * 只有 App 和支付宝小程序，结算走支付宝免密代扣。
     */
    const val PANG_GUAI_NAME = "胖乖生活"
    const val PANG_GUAI_WEB = "https://www.penguin-smart.com"

    /** 支付宝：胖乖生活的小程序宿主，取水 / 洗衣都是扫设备码进小程序结算 */
    const val ALIPAY = "com.eg.android.AlipayGphone"

    /** 微信：校趣多、驿点餐都只在小程序里，统一走微信 */
    const val WEIXIN = "com.tencent.mm"

    /** 微信主界面 Activity，显式启动时用来避开双开选择弹窗 */
    const val WEIXIN_LAUNCHER = "com.tencent.mm.ui.LauncherUI"
}

/** 判断某个包是否装在本机（Android 11+ 需要在 manifest 里声明 queries） */
internal fun Context.isPackageInstalled(pkg: String): Boolean =
    runCatching { packageManager.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false)

/** 直接拉起已安装的 App，失败返回 false */
internal fun Context.launchPackage(pkg: String): Boolean {
    val intent = packageManager.getLaunchIntentForPackage(pkg) ?: return false
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { startActivity(intent); true }.getOrDefault(false)
}

/**
 * 拉起微信主界面。
 *
 * 用显式 ComponentName 而不是 getLaunchIntentForPackage：本机开了微信双开，
 * 走隐式启动会被 MIUI 的 XSpaceResolveActivity 拦成「请选择要使用的应用」，
 * 每次点卡片都要多选一次。显式指定主微信的 LauncherUI 可以绕过这个弹窗。
 */
internal fun Context.launchWeixin(): Boolean {
    val intent = Intent(Intent.ACTION_MAIN).apply {
        setClassName(CampusApps.WEIXIN, CampusApps.WEIXIN_LAUNCHER)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    }
    if (runCatching { startActivity(intent); true }.getOrDefault(false)) return true
    return launchPackage(CampusApps.WEIXIN)
}

/**
 * 拉起支付宝。
 *
 * 胖乖生活的小程序挂在支付宝里，但小程序不能由第三方 App 直接指定打开，
 * 这里只负责把支付宝拉起来（首页或扫一扫），后续点哪由用户自己决定。
 * 优先包名启动，失败再走 alipays scheme。
 */
internal fun Context.launchAlipay(): Boolean {
    if (launchPackage(CampusApps.ALIPAY)) return true
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("alipays://platformapi/startapp"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { startActivity(intent); true }.getOrDefault(false)
}

/**
 * 把资源里的二维码写进相册，方便本机微信「扫一扫 → 相册」选图。
 *
 * Android 10 起走 MediaStore，不需要存储权限；先落 DCIM/Camera，
 * 失败再用系统 insertImage 兜底（落到 Pictures）。
 */
internal fun saveQrToGallery(context: Context, resId: Int, fileName: String): Boolean {
    val bitmap: Bitmap = BitmapFactory.decodeResource(context.resources, resId) ?: return false
    val resolver = context.contentResolver

    val byInsert = runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$fileName.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/Camera")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@runCatching false
        val written = resolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        } ?: false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        }
        written
    }.onFailure { android.util.Log.e("YdcQr", "insert failed", it) }.getOrDefault(false)
    if (byInsert) return true

    return runCatching {
        val uri = MediaStore.Images.Media.insertImage(resolver, bitmap, fileName, "驿点餐门店二维码")
        !uri.isNullOrEmpty()
    }.onFailure { android.util.Log.e("YdcQr", "insertImage failed", it) }.getOrDefault(false)
}

/** 用浏览器 / 应用商店打开链接，失败返回 false */
internal fun Context.openLink(url: String): Boolean {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { startActivity(intent); true }.getOrDefault(false)
}

/**
 * 交给微信打开一个链接（微信内置浏览器），而不是系统浏览器。
 * 校趣多的入口页在微信里会引导进「校趣多」小程序，和驿点餐的进入方式保持一致。
 * 微信没装或拒绝处理时回落到系统浏览器。
 */
internal fun Context.openInWeixin(url: String): Boolean {
    if (isPackageInstalled(CampusApps.WEIXIN)) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setPackage(CampusApps.WEIXIN)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { startActivity(intent); true }.getOrDefault(false)) return true
    }
    return openLink(url)
}
