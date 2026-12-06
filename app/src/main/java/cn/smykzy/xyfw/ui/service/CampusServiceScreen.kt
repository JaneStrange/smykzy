package cn.smykzy.xyfw.ui.service

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Shower
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import cn.smykzy.xyfw.R
import cn.smykzy.xyfw.data.yxy.YxyApi
import cn.smykzy.xyfw.data.yxy.YxyStore
import cn.smykzy.xyfw.ui.navigation.PageStack
import cn.smykzy.xyfw.ui.profile.SettingsHint
import cn.smykzy.xyfw.ui.profile.SettingsItem
import cn.smykzy.xyfw.ui.profile.SettingsSection
import cn.smykzy.xyfw.widget.WidgetGuideDialog
import cn.smykzy.xyfw.ui.theme.InkDark
import cn.smykzy.xyfw.ui.theme.InkMid
import cn.smykzy.xyfw.ui.theme.appBackground
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 校园服务：第三方校园服务入口。
 *
 * 易校园走站内接口（登录后直接显示校园卡余额，见 [YxyScreen]）；
 * 校趣多、驿点餐仍然只是入口跳转 —— 前者要微信 code 换 token，后者只有小程序。
 */
@Composable
fun CampusServiceScreen() {
    val context = LocalContext.current
    val store = remember { YxyStore(context) }
    val stack = remember { mutableStateListOf(PAGE_HOME) }
    // 从易校园页返回时 +1，让首页重新读一次登录态与余额
    var tick by remember { mutableStateOf(0) }

    PageStack(
        stack = stack,
        onBack = {
            if (stack.size > 1) {
                stack.removeAt(stack.lastIndex)
                tick++
            }
        },
    ) { page ->
        when (page) {
            PAGE_YXY -> YxyScreen(
                onBack = {
                    if (stack.size > 1) {
                        stack.removeAt(stack.lastIndex)
                        tick++
                    }
                },
                onOpenApp = { context.launchPackage(CampusApps.YI_XIAO_YUAN) },
            )
            else -> CampusServiceHome(
                tick = tick,
                onOpenYxy = { if (stack.lastOrNull() != PAGE_YXY) stack.add(PAGE_YXY) },
            )
        }
    }
}

private const val PAGE_HOME = "home"
private const val PAGE_YXY = "yxy"

@Composable
private fun CampusServiceHome(
    tick: Int,
    onOpenYxy: () -> Unit,
) {
    val context = LocalContext.current
    var installed by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    var showYidiancanQr by remember { mutableStateOf(false) }
    var showWidgetGuide by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val store = remember { YxyStore(context) }
    val yxyLoggedIn = remember(tick) { store.loggedIn }
    var yxyBalance by remember(tick) { mutableStateOf(store.balance) }

    LaunchedEffect(Unit) { installed = context.isPackageInstalled(CampusApps.YI_XIAO_YUAN) }
    LaunchedEffect(toast) {
        toast?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            toast = null
        }
    }

    // 校趣多、驿点餐都只有微信小程序，微信不向第三方 App 开放「直接打开指定小程序」，
    // 这里只负责把微信拉起来并说清楚下一步在哪点，不借助无障碍等敏感权限。
    val openMiniProgram: (String, String) -> Unit = { name, label ->
        when {
            !context.isPackageInstalled(CampusApps.WEIXIN) ->
                toast = "未安装微信，无法打开${label}小程序"

            context.launchWeixin() ->
                toast = "微信已打开：下拉首页「最近使用的小程序」，点「${name}」即可"

            else -> toast = "打开微信失败"
        }
    }

    // 胖乖生活挂在支付宝里：热水、直饮水、洗衣机都是扫设备二维码进小程序结算
    val openAlipayMiniProgram: (String, String) -> Unit = { name, label ->
        when {
            !context.isPackageInstalled(CampusApps.ALIPAY) ->
                toast = "未安装支付宝，无法打开${label}小程序"

            context.launchAlipay() ->
                toast = "支付宝已打开：扫设备上的二维码，或首页搜索「${name}」进入小程序"

            else -> toast = "打开支付宝失败"
        }
    }

    Column(
        Modifier.fillMaxSize().background(appBackground()).statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("校园服务", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = InkDark, letterSpacing = 0.3.sp)
            Text("校园卡、校园网与校园餐饮的统一入口", fontSize = 14.sp, color = InkMid)
        }

        SettingsSection("校园卡与缴费") {
            SettingsItem(
                "易校园",
                Icons.Outlined.CreditCard,
                if (yxyLoggedIn) "校园卡余额、消费明细；已在本机登录，点开直接查余额"
                else "校园卡余额、充值、消费明细，学费 / 电费 / 水费缴纳；可站内登录查询",
                value = when {
                    yxyLoggedIn && yxyBalance >= 0 -> "¥" + String.format(Locale.CHINA, "%.2f", yxyBalance)
                    yxyLoggedIn -> "已登录"
                    else -> "站内登录"
                },
                onClick = { onOpenYxy() },
                divider = installed,
            )
            if (installed) {
                SettingsItem(
                    "打开易校园 App",
                    Icons.Outlined.CreditCard,
                    "充值、缴费、挂失等需要原生 App 的操作",
                    value = "App",
                    onClick = { if (!context.launchPackage(CampusApps.YI_XIAO_YUAN)) toast = "未安装易校园" },
                )
            }
        }

        SettingsSection("校园网") {
            SettingsItem(
                "校趣多",
                Icons.Outlined.Wifi,
                "卓智校园网套餐、剩余流量、密码与报修；微信小程序，点开直达",
                value = "微信小程序",
                onClick = { openMiniProgram("校趣多", "校趣多") },
            )
        }

        SettingsSection("食堂与餐饮") {
            SettingsItem(
                "驿点餐",
                Icons.Outlined.Restaurant,
                "食堂包厢团餐在线点餐、扫码买单；点开显示门店二维码，微信扫一扫直接进小程序",
                value = "微信小程序",
                onClick = { showYidiancanQr = true },
            )
        }

        SettingsSection("宿舍生活") {
            SettingsItem(
                "胖乖生活",
                Icons.Outlined.Shower,
                "宿舍热水、直饮水、洗衣机与吹风机；扫设备二维码取水，支付宝免密结算",
                value = "支付宝小程序",
                onClick = { openAlipayMiniProgram("胖乖生活", "胖乖生活") },
            )
        }

        SettingsSection("桌面") {
            SettingsItem(
                "下一节课小组件",
                Icons.Outlined.Widgets,
                "桌面卡片显示下一节课倒计时、教室与今日课程；点开可一键添加到桌面",
                value = "2×2 / 4×2",
                onClick = { showWidgetGuide = true },
            )
        }

        if (!yxyLoggedIn) {
            SettingsHint("易校园支持站内登录查余额；校趣多、驿点餐、胖乖生活仍在各自的 App / 小程序里登录。")
        }
        SettingsHint("易校园由正元智慧 / 云马智慧提供，校趣多由卓智网络提供，驿点餐由新大陆国通星驿提供，胖乖生活由杭州企鹅科技提供，均与学校无关，服务条款以对方为准。")
    }

    // 提前预热一次余额，让卡片起手就有数字（失败静默，进页再看具体错误）
    LaunchedEffect(yxyLoggedIn) {
        if (!yxyLoggedIn) return@LaunchedEffect
        val token = store.token ?: return@LaunchedEffect
        if (store.balance >= 0) return@LaunchedEffect
        scope.launch {
            runCatching { YxyApi.cardMoney(token, store.deviceId) }
                .onSuccess { info ->
                    info.balance?.let {
                        store.balance = it
                        store.balanceAt = System.currentTimeMillis()
                        yxyBalance = it
                    }
                }
        }
    }

    if (showYidiancanQr) {
        YidiancanQrDialog(
            onClose = { showYidiancanQr = false },
            onSaved = {
                toast = "二维码已存入相册：微信 扫一扫 → 相册 → 选中该图"
            },
        )
    }

    if (showWidgetGuide) {
        WidgetGuideDialog(onClose = { showWidgetGuide = false })
    }
}

/**
 * 驿点餐门店二维码。
 *
 * 这条链接被小程序后台配成了「扫普通链接二维码打开小程序」，
 * 微信扫码会直接落到「三明市沙县区职教园第二食堂」的门店列表。
 */
@Composable
private fun YidiancanQrDialog(
    onClose: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier
                .background(Color.White, RoundedCornerShape(26.dp))
                .padding(horizontal = 24.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("驿点餐", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = InkDark)
            Text("三明市沙县区职教园第二食堂", fontSize = 13.sp, color = InkMid)
            Image(
                painter = painterResource(R.drawable.yidiancan_qr),
                contentDescription = "驿点餐门店二维码",
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(232.dp).background(Color.White),
            )
            Text(
                "另一台手机：微信「扫一扫」直接扫这个码\n同一台手机：先点「保存到相册」，微信 扫一扫 → 右上角相册 → 选中该图",
                fontSize = 12.sp,
                color = InkMid,
                textAlign = TextAlign.Center,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        if (saveQrToGallery(context, R.drawable.yidiancan_qr, "驿点餐")) onSaved()
                    },
                ) { Text("保存到相册", fontSize = 15.sp) }
                TextButton(onClick = onClose) { Text("关闭", fontSize = 15.sp) }
            }
        }
    }
}
