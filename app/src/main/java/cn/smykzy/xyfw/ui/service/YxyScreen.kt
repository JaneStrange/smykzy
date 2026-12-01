package cn.smykzy.xyfw.ui.service

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.smykzy.xyfw.data.yxy.YxyApi
import cn.smykzy.xyfw.data.yxy.YxyStore
import cn.smykzy.xyfw.ui.profile.SettingsHint
import cn.smykzy.xyfw.ui.theme.BrandGreen
import cn.smykzy.xyfw.ui.theme.CardWhite
import cn.smykzy.xyfw.ui.theme.InkDark
import cn.smykzy.xyfw.ui.theme.InkGray
import cn.smykzy.xyfw.ui.theme.InkMid
import cn.smykzy.xyfw.ui.theme.appBackground
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 易校园站内页：登录 + 校园卡余额。
 *
 * 密码登录本身不需要验证码；服务端按 `deviceId` 做设备校验，不认识的设备号一律回
 * `205 设备变更`。官方 App 的设备号存放在其私有目录，第三方 App 无法读取（需 root），
 * 所以站内登录在普通权限下拿不到 token，只能在 205 时引导去官方 App 看余额。
 */
@Composable
fun YxyScreen(
    onBack: () -> Unit,
    onOpenApp: () -> Unit,
) {
    val context = LocalContext.current
    val store = remember { YxyStore(context) }
    val scope = rememberCoroutineScope()

    var mobile by remember { mutableStateOf(store.mobile) }
    var password by remember { mutableStateOf(store.password.orEmpty()) }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var loggedIn by remember { mutableStateOf(store.loggedIn) }
    var balance by remember { mutableStateOf(store.balance) }
    var balanceAt by remember { mutableStateOf(store.balanceAt) }
    var cardNo by remember { mutableStateOf(store.cardNo) }
    var holder by remember { mutableStateOf(store.holderName) }
    var studentNo by remember { mutableStateOf(store.studentNo) }
    var className by remember { mutableStateOf(store.className) }
    var error by remember { mutableStateOf<String?>(null) }
    var deviceChanged by remember { mutableStateOf(false) }

    // 验证码登录：密码路会被「205 设备变更」挡住，验证码路能正常进站
    var bySms by remember { mutableStateOf(false) }
    var captchaBytes by remember { mutableStateOf<ByteArray?>(null) }
    var captchaInput by remember { mutableStateOf("") }
    var secToken by remember { mutableStateOf<String?>(null) }
    var smsCode by remember { mutableStateOf("") }
    var smsSent by remember { mutableStateOf(false) }
    var countdown by remember { mutableStateOf(0) }

    fun refresh(showError: Boolean, retried: Boolean = false) {
        val token = store.token ?: return
        scope.launch {
            busy = true
            runCatching {
                YxyApi.cardMoney(
                    token = token,
                    deviceId = store.deviceId,
                    uuToken = store.uuToken,
                    userId = store.userId,
                    schoolCode = store.schoolCode,
                )
            }
                .onSuccess {
                    if (it.balance != null) {
                        balance = it.balance
                        store.balance = it.balance
                        balanceAt = System.currentTimeMillis()
                        store.balanceAt = balanceAt
                    }
                    it.cardNo?.let { v -> cardNo = v; store.cardNo = v }
                    it.name?.let { v -> holder = v; store.holderName = v }
                    error = null
                }
                .onFailure { e ->
                    if (showError) error = friendly(e)
                    // token 失效就退回登录态，避免一直拿旧 token 打接口
                    if (e is YxyApi.ApiException && e.code in intArrayOf(401, 403, 203, 206)) {
                        store.logout(); loggedIn = false
                    } else if (!retried && e is YxyApi.ApiException && e.code == 204) {
                        // 会话被顶掉时，用记住的密码静默重登一次再查，省得用户手动退出
                        val pwd = store.password
                        val phone = store.mobile
                        if (!pwd.isNullOrBlank() && phone.length == 11) {
                            val again = runCatching { YxyApi.login(phone, pwd, store.deviceId) }.getOrNull()
                            if (again != null) {
                                store.token = again.token
                                store.uuToken = again.uuToken
                                store.userId = again.userId
                                store.schoolCode = again.schoolCode
                                loggedIn = true
                                busy = false
                                refresh(showError, retried = true)
                                return@launch
                            }
                        }
                    }
                }
            busy = false
        }
    }

    fun persistSession(session: YxyApi.Session) {
        store.token = session.token
        store.uuToken = session.uuToken
        store.userId = session.userId
        store.schoolCode = session.schoolCode
        store.mobile = mobile.trim()
        session.cardNo?.let { store.cardNo = it; cardNo = it }
        session.name?.let { store.holderName = it; holder = it }
        session.studentNo?.let { store.studentNo = it; studentNo = it }
        session.className?.let { store.className = it; className = it }
        session.school?.let { store.schoolName = it }
        loggedIn = true
    }

    fun loadCaptcha() {
        if (mobile.length != 11) {
            error = "先填 11 位手机号"
            return
        }
        scope.launch {
            busy = true
            error = null
            runCatching {
                val st = YxyApi.securityToken(store.deviceId)
                secToken = st
                YxyApi.imageCaptcha(store.deviceId, mobile.trim(), st)
            }
                .onSuccess { captchaBytes = it; captchaInput = "" }
                .onFailure { error = friendly(it) }
            busy = false
        }
    }

    fun sendSmsCode() {
        val st = secToken
        if (st == null) {
            error = "先获取图形验证码"
            return
        }
        if (captchaInput.isBlank()) {
            error = "图形验证码要填"
            return
        }
        scope.launch {
            busy = true
            error = null
            runCatching { YxyApi.sendLoginCode(store.deviceId, mobile.trim(), st, captchaInput.trim()) }
                .onSuccess {
                    smsSent = true
                    countdown = 60
                    // 短信发出去后旧图形码已作废，换一张备用
                    captchaBytes = null
                    secToken = null
                }
                .onFailure { e ->
                    error = friendly(e)
                    // 图形码错了换一张，别让用户对着废码重试
                    if ((e as? YxyApi.ApiException)?.message?.contains("验证码错误") == true) {
                        captchaBytes = null
                        secToken = null
                    }
                }
            busy = false
        }
    }

    fun loginBySms() {
        if (smsCode.trim().length < 4) {
            error = "短信验证码要填全"
            return
        }
        scope.launch {
            busy = true
            error = null
            deviceChanged = false
            runCatching { YxyApi.loginByCode(store.deviceId, mobile.trim(), smsCode.trim()) }
                .onSuccess { session ->
                    persistSession(session)
                    refresh(true)
                }
                .onFailure { e ->
                    val code = (e as? YxyApi.ApiException)?.code
                    deviceChanged = code == 205
                    error = friendly(e)
                }
            busy = false
        }
    }

    // 短信重发倒计时
    LaunchedEffect(countdown) {
        if (countdown > 0) {
            kotlinx.coroutines.delay(1000)
            countdown -= 1
        }
    }

    fun doLogin() {
        if (mobile.isBlank() || password.isBlank()) {
            error = "手机号和密码都要填"
            return
        }
        scope.launch {
            busy = true
            error = null
            deviceChanged = false
            runCatching { YxyApi.login(mobile.trim(), password, store.deviceId) }
                .onSuccess { session ->
                    persistSession(session)
                    store.password = password
                    refresh(true)
                }
                .onFailure { e ->
                    val code = (e as? YxyApi.ApiException)?.code
                    deviceChanged = code == 205
                    error = friendly(e)
                }
            busy = false
        }
    }

    // 已登录时进页面自动刷一次余额（缓存超过 5 分钟或没有缓存）
    LaunchedEffect(Unit) {
        if (store.loggedIn && (balance < 0 || System.currentTimeMillis() - balanceAt > 5 * 60_000)) refresh(true)
    }

    Column(
        Modifier.fillMaxSize().background(appBackground()).statusBarsPadding().imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", tint = InkDark, modifier = Modifier.size(24.dp))
            }
            Text("易校园", color = InkDark, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }

        if (loggedIn) {
            BalanceCard(balance, balanceAt, cardNo, holder)
            if (!studentNo.isNullOrBlank() || !className.isNullOrBlank()) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CardWhite)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("易校园档案", fontSize = 12.sp, color = InkGray)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("学号", fontSize = 13.sp, color = InkGray)
                        Text(studentNo ?: "--", fontSize = 13.sp, color = InkDark)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("班级", fontSize = 13.sp, color = InkGray)
                        Text(className ?: "--", fontSize = 13.sp, color = InkDark)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = { refresh(true) },
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandGreen),
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                    else Text("刷新余额", fontSize = 14.sp)
                }
                Button(
                    onClick = { store.logout(); loggedIn = false; balance = -1.0 },
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = CardWhite, contentColor = InkMid),
                ) { Text("退出登录", fontSize = 14.sp) }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                LoginTab("密码登录", active = !bySms) { bySms = false; error = null }
                LoginTab("验证码登录", active = bySms) { bySms = true; error = null }
            }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CardWhite)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = mobile,
                    onValueChange = { mobile = it.filter { c -> c.isDigit() }.take(11) },
                    label = { Text("手机号") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (!bySms) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("易校园密码") },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    "显示密码", tint = InkGray, modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { doLogin() },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandGreen),
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                        else Text("登录并读取校园卡", fontSize = 15.sp)
                    }
                    if (deviceChanged) {
                        TextButton(onClick = { bySms = true; error = null }) {
                            Text("改用验证码登录", fontSize = 13.sp, color = BrandGreen)
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = captchaInput,
                            onValueChange = { captchaInput = it.take(6) },
                            label = { Text("图形验证码") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        val bmp = remember(captchaBytes) {
                            captchaBytes?.let {
                                runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull()
                            }
                        }
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "换一张",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .width(96.dp).height(40.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { loadCaptcha() },
                            )
                        } else {
                            Button(
                                onClick = { loadCaptcha() },
                                enabled = !busy,
                                modifier = Modifier.height(40.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = InkMid),
                            ) { Text("获取图形码", fontSize = 12.sp) }
                        }
                    }
                    Button(
                        onClick = { sendSmsCode() },
                        enabled = !busy && countdown == 0,
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = InkDark),
                    ) {
                        Text(if (countdown > 0) "${countdown}s 后可重发" else "发送短信验证码", fontSize = 14.sp)
                    }
                    OutlinedTextField(
                        value = smsCode,
                        onValueChange = { smsCode = it.filter { c -> c.isDigit() }.take(6) },
                        label = { Text("短信验证码") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { loginBySms() },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandGreen),
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                        else Text("验证码登录", fontSize = 15.sp)
                    }
                    Text(
                        "验证码登录不受「一台设备在线」限制，官方易校园开着也能进；" +
                            "短信里的验证码 10 分钟内有效。",
                        fontSize = 12.sp, color = InkGray,
                    )
                }
            }
            SettingsHint("手机号密码只保存在本机（系统级加密），查询时直接请求易校园服务器，不经过任何中转。")
        }

        if (loggedIn) {
            SettingsHint(
                "会话凭证：token " + (if (store.token.isNullOrBlank()) "缺失" else "已保存") +
                    " · uuToken " + (if (store.uuToken.isNullOrBlank()) "缺失" else "已保存") +
                    " · 档案 " + (if (studentNo.isNullOrBlank()) "未读取" else "已读取"),
            )
        }

        error?.let { SettingsHint(it, error = true) }
        SettingsHint("易校园由正元智慧 / 云马智慧提供，与学校无关；接口若变更，余额会显示为不可用。")
    }
}

@Composable
private fun LoginTab(text: String, active: Boolean, onClick: () -> Unit) {
    Column(Modifier.clickable { onClick() }) {
        Text(
            text,
            fontSize = 15.sp,
            color = if (active) InkDark else InkGray,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
        )
        Spacer(Modifier.height(5.dp))
        Spacer(
            Modifier.width(20.dp).height(2.dp)
                .background(if (active) BrandGreen else Color.Transparent),
        )
    }
}

@Composable
private fun BalanceCard(balance: Double, at: Long, cardNo: String?, holder: String?) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardWhite).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("校园卡余额", fontSize = 13.sp, color = InkGray)
        Row(verticalAlignment = Alignment.Bottom) {
            Text("¥", fontSize = 20.sp, color = InkDark, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 6.dp, end = 2.dp))
            Text(
                if (balance < 0) "--" else String.format(Locale.CHINA, "%.2f", balance),
                fontSize = 40.sp, fontWeight = FontWeight.Bold, color = InkDark,
            )
        }
        val meta = buildList {
            holder?.let { add(it) }
            cardNo?.let { add("卡号 $it") }
            if (at > 0) add(SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(at)) + " 更新")
        }
        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), fontSize = 12.sp, color = InkMid)
        Spacer(Modifier.height(2.dp))
    }
}

private fun friendly(e: Throwable): String {
    val api = e as? YxyApi.ApiException
    if (api == null) return "网络请求失败：" + (e.message ?: e.javaClass.simpleName)
    return when (api.code) {
        205 -> "密码没问题，卡在「设备变更」：易校园同一账号只允许一台设备在线，官方 App 登录着的时候，任何第三方设备号登录都会被拒。点上面的「验证码登录」可以直接进去。"
        204 -> if (api.message.contains("登出")) {
            "服务端认出账号了，但这个会话已经被顶掉（在别处重新登录过）。退出登录再登一次就能查余额。\n诊断：" + api.message
        } else {
            "服务端没认出这次请求的身份。\n诊断：" + api.message
        }
        -1, -2, -3 -> api.message
        else -> if (api.message.isBlank()) "易校园返回错误码 ${api.code}" else api.message
    }
}
