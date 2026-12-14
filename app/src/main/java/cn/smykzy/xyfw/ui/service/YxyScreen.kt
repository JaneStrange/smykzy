package cn.smykzy.xyfw.ui.service

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 易校园站内页：登录 + 易校园档案（姓名 / 学校 / 学号 / 班级）。
 *
 * 余额接口（compus 系列）在服务端还有一层 native 签名校验（sign 由加固过的
 * `libyischool.so` 现算），第三方 App 拿不到，会一直回 `219 鉴权失败`，
 * 所以这里只做登录与档案展示，余额引导到官方 App 查看。
 *
 * 密码登录不需要验证码，但服务端按 `deviceId` 做设备校验，陌生设备一律回
 * `205 设备变更`，此时自动切到验证码登录；验证过一次后该 deviceId 会被信任，
 * 之后密码可直登。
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
    var holder by remember { mutableStateOf(store.holderName) }
    var studentNo by remember { mutableStateOf(store.studentNo) }
    var className by remember { mutableStateOf(store.className) }
    var schoolName by remember { mutableStateOf(store.schoolName) }
    var cardNo by remember { mutableStateOf(store.cardNo) }
    var avatarUrl by remember { mutableStateOf(store.avatar) }
    var error by remember { mutableStateOf<String?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }

    // 验证码登录：密码路会被「205 设备变更」挡住，验证码路能正常进站
    var bySms by remember { mutableStateOf(false) }
    var captchaBytes by remember { mutableStateOf<ByteArray?>(null) }
    var captchaInput by remember { mutableStateOf("") }
    var secToken by remember { mutableStateOf<String?>(null) }
    var smsCode by remember { mutableStateOf("") }
    var smsSent by remember { mutableStateOf(false) }
    var countdown by remember { mutableStateOf(0) }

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
        session.school?.let { store.schoolName = it; schoolName = it }
        session.avatar?.let { store.avatar = it; avatarUrl = it }
        loggedIn = true
    }

    /** 同步资料：用记住的密码静默重登一次，把服务端最新的档案拉回来 */
    fun syncProfile() {
        val pwd = store.password
        val phone = store.mobile
        if (pwd.isNullOrBlank() || phone.length != 11) {
            error = "验证码登录不保存密码，退出后重新登录即可更新资料"
            return
        }
        scope.launch {
            busy = true
            error = null
            runCatching { YxyApi.login(phone, pwd, store.deviceId) }
                .onSuccess { session ->
                    persistSession(session)
                    toast = "资料已更新"
                }
                .onFailure { e -> error = friendly(e) }
            busy = false
        }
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
            runCatching { YxyApi.loginByCode(store.deviceId, mobile.trim(), smsCode.trim()) }
                .onSuccess { session -> persistSession(session); toast = "登录成功" }
                .onFailure { e -> error = friendly(e) }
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

    // 切到验证码登录时自动取一张图形码，别让用户先点一次「获取图形码」
    LaunchedEffect(bySms) {
        if (bySms && captchaBytes == null && secToken == null && mobile.length == 11) loadCaptcha()
    }

    fun doLogin() {
        if (mobile.isBlank() || password.isBlank()) {
            error = "手机号和密码都要填"
            return
        }
        scope.launch {
            busy = true
            error = null
            runCatching { YxyApi.login(mobile.trim(), password, store.deviceId) }
                .onSuccess { session ->
                    persistSession(session)
                    store.password = password
                    toast = "登录成功"
                }
                .onFailure { e ->
                    // 205 是设备校验没过：不解释原因，直接切到验证码登录
                    if ((e as? YxyApi.ApiException)?.code == 205) {
                        bySms = true
                        error = null
                    } else {
                        error = friendly(e)
                    }
                }
            busy = false
        }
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
            ProfileCard(
                name = holder,
                school = schoolName,
                studentNo = studentNo,
                className = className,
                cardNo = cardNo,
                mobile = store.mobile,
                avatarUrl = avatarUrl,
            )

            Button(
                onClick = { syncProfile() },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BrandGreen),
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                else Text("同步资料", fontSize = 15.sp)
            }
            Button(
                onClick = onOpenApp,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CardWhite, contentColor = InkDark),
            ) { Text("打开易校园 App 查余额", fontSize = 15.sp) }
            Button(
                onClick = { store.logout(); loggedIn = false },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(44.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CardWhite, contentColor = InkMid),
            ) { Text("退出登录", fontSize = 14.sp) }

            toast?.let { SettingsHint(it) }
            error?.let { SettingsHint(it, error = true) }
            SettingsHint("校园卡余额需要官方 App 现算的请求签名，本应用无法代查；充值、缴费、挂失同样请在官方 App 内完成。")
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
                        else Text("登录易校园", fontSize = 15.sp)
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
                                runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull()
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
                        "第一次在陌生设备登录会被要求验证码，验证通过后这台设备会被记住；" +
                            "短信里的验证码 10 分钟内有效。",
                        fontSize = 12.sp, color = InkGray,
                    )
                }
            }
            toast?.let { SettingsHint(it) }
            error?.let { SettingsHint(it, error = true) }
            SettingsHint("手机号密码只保存在本机（系统级加密），登录时直接请求易校园服务器，不经过任何中转。")
        }

        SettingsHint("易校园由正元智慧 / 云马智慧提供，与学校无关；接口若变更，登录会直接失败并提示原因。")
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
private fun ProfileCard(
    name: String?,
    school: String?,
    studentNo: String?,
    className: String?,
    cardNo: String?,
    mobile: String,
    avatarUrl: String?,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardWhite).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(name, avatarUrl)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    name ?: "已登录",
                    fontSize = 20.sp, fontWeight = FontWeight.Bold, color = InkDark,
                )
                if (!school.isNullOrBlank()) Text(school, fontSize = 12.sp, color = InkGray)
            }
        }
        Spacer(Modifier.height(2.dp))
        ProfileRow("学号", studentNo)
        ProfileRow("班级", className)
        ProfileRow("手机号", maskMobile(mobile))
        if (!cardNo.isNullOrBlank()) ProfileRow("卡号", cardNo)
    }
}

@Composable
private fun ProfileRow(label: String, value: String?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 13.sp, color = InkGray)
        Text(value ?: "--", fontSize = 13.sp, color = InkDark)
    }
}

/** 头像：优先显示服务端给的小图案，取不到就退化成一个绿色圆底 + 姓氏 */
@Composable
private fun Avatar(name: String?, url: String?) {
    var bmp by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) {
        if (url.isNullOrBlank()) return@LaunchedEffect
        bmp = withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 8_000
                }
                conn.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
    }
    Box(
        Modifier.size(56.dp).clip(CircleShape).background(BrandGreen.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        val image = bmp
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                name?.trim()?.take(1) ?: "易",
                fontSize = 22.sp, fontWeight = FontWeight.Bold, color = BrandGreen,
            )
        }
    }
}

private fun maskMobile(mobile: String): String =
    if (mobile.length == 11) mobile.substring(0, 3) + "****" + mobile.substring(7) else mobile

private fun friendly(e: Throwable): String {
    val api = e as? YxyApi.ApiException
    if (api == null) return "网络请求失败：" + (e.message ?: e.javaClass.simpleName)
    return when (api.code) {
        205 -> api.message.ifBlank { "设备校验未通过，请改用验证码登录。" }
        204 -> api.message.ifBlank { "登录已过期，请重新登录。" }
        -1, -2, -3 -> api.message
        else -> if (api.message.isBlank()) "易校园返回错误码 ${api.code}" else api.message
    }
}
