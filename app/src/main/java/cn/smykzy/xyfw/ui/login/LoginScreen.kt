package cn.smykzy.xyfw.ui.login

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.smykzy.xyfw.ui.MainViewModel
import cn.smykzy.xyfw.ui.theme.BrandGreen
import cn.smykzy.xyfw.ui.theme.BrandGreenSoft
import cn.smykzy.xyfw.ui.theme.CardWhite
import cn.smykzy.xyfw.ui.theme.InkDark
import cn.smykzy.xyfw.ui.theme.InkGray
import cn.smykzy.xyfw.ui.theme.InkMid

@Composable
fun LoginScreen(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Box(
        Modifier
            .fillMaxSize()
            .background(cn.smykzy.xyfw.ui.theme.SageBg)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 26.dp)
        ) {
            Spacer(Modifier.height(64.dp))

            // 品牌区
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(BrandGreenSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.CalendarMonth,
                    contentDescription = null,
                    tint = BrandGreen,
                    modifier = Modifier.size(30.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            Text("三明医科院", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = InkDark)
            Text("登录教务系统，自动同步你的课表", fontSize = 13.sp, color = InkMid)
            Spacer(Modifier.height(26.dp))

            TeachingLoginForm(viewModel)

            Spacer(Modifier.height(18.dp))
            Text(
                "账号密码仅保存在本机（系统级加密存储），\n课表数据直连学校教务系统获取",
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = InkGray,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = { viewModel.reopenWelcome() }, enabled = !state.loginBusy,
                modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("欢迎与初次设置", fontSize = 12.sp, color = InkMid)
            }
        }
    }
}

@Composable
internal fun TeachingLoginForm(viewModel: MainViewModel, submitLabel: String = "登录") {
    val state by viewModel.state.collectAsStateWithLifecycle()

    var account by rememberSaveable { mutableStateOf(state.settings.account) }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var remember by rememberSaveable { mutableStateOf(true) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var baseUrl by rememberSaveable { mutableStateOf(state.settings.baseUrl) }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(CardWhite)
            .padding(20.dp)
    ) {
        FieldLabel("学号")
        OutlinedTextField(
            value = account,
            onValueChange = { account = it },
            placeholder = { Text("请输入学号", color = InkGray) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth(),
            colors = focusColors(),
        )

        Spacer(Modifier.height(14.dp))
        FieldLabel("密码")
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            placeholder = { Text("请输入密码", color = InkGray) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                Icon(
                    if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = "显示/隐藏密码",
                    tint = InkGray,
                    modifier = Modifier
                        .size(20.dp)
                        .clickable { showPassword = !showPassword },
                )
            },
            modifier = Modifier.fillMaxWidth(),
            colors = focusColors(),
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { remember = !remember }
                .padding(top = 4.dp),
        ) {
            Checkbox(
                checked = remember,
                onCheckedChange = { remember = it },
                colors = CheckboxDefaults.colors(checkedColor = BrandGreen),
            )
            Text("记住密码并自动更新课表", fontSize = 13.sp, color = InkMid)
        }

        TextButton(onClick = { advanced = !advanced }) {
            Text(
                if (advanced) "收起服务器设置" else "服务器设置",
                fontSize = 12.sp,
                color = InkGray,
            )
        }
        AnimatedVisibility(visible = advanced) {
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = { Text("教务系统地址", fontSize = 12.sp, color = InkMid) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = focusColors(),
            )
        }

        Spacer(Modifier.height(14.dp))

        Button(
            onClick = {
                viewModel.login(account.trim(), password, baseUrl.trim(), remember)
            },
            enabled = !state.loginBusy,
            shape = RoundedCornerShape(24.dp),
            colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            if (state.loginBusy) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp),
                )
            } else {
                Text(submitLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        state.loginError?.let { message ->
            Spacer(Modifier.height(10.dp))
            Text(
                message,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    // 教务强制图形验证码：登录前先弹窗让用户认图输入
    state.captchaImage?.let { image ->
        CaptchaDialog(
            image = image,
            hint = state.captchaHint,
            busy = state.loginBusy,
            onSubmit = { viewModel.submitCaptcha(it) },
            onRefresh = { viewModel.refreshCaptcha() },
            onCancel = { viewModel.cancelCaptcha() },
        )
    }
}

@Composable
private fun CaptchaDialog(
    image: String,
    hint: String?,
    busy: Boolean,
    onSubmit: (String) -> Unit,
    onRefresh: () -> Unit,
    onCancel: () -> Unit,
) {
    var code by rememberSaveable(image) { mutableStateOf("") }
    Dialog(onDismissRequest = { if (!busy) onCancel() }) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(CardWhite)
                .padding(20.dp)
        ) {
            Text("输入验证码", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = InkDark)
            Spacer(Modifier.height(6.dp))
            Text("教务系统登录需要图形验证码", fontSize = 12.sp, color = InkGray)
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.take(8) },
                    placeholder = { Text("验证码", color = InkGray) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.weight(1f),
                    colors = focusColors(),
                )
                Spacer(Modifier.size(12.dp))
                Box(
                    Modifier
                        .size(width = 110.dp, height = 42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(BrandGreenSoft)
                        .clickable(enabled = !busy) { onRefresh() },
                    contentAlignment = Alignment.Center,
                ) {
                    val bitmap = remember(image) { decodeCaptcha(image) }
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = "点击刷新验证码",
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text("点此刷新", fontSize = 12.sp, color = BrandGreen)
                    }
                }
            }
            hint?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCancel, enabled = !busy) {
                    Text("取消", fontSize = 14.sp, color = InkMid)
                }
                Spacer(Modifier.size(8.dp))
                Button(
                    onClick = { onSubmit(code) },
                    enabled = !busy,
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
                    modifier = Modifier.height(42.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    } else {
                        Text("确定", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

private fun decodeCaptcha(base64: String): ImageBitmap? = runCatching {
    val bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
}.getOrNull()

@Composable
private fun FieldLabel(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = InkMid,
        modifier = Modifier.padding(bottom = 6.dp),
    )
}

@Composable
private fun focusColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    focusedBorderColor = BrandGreen,
    cursorColor = BrandGreen,
    unfocusedContainerColor = CardWhite,
    focusedContainerColor = CardWhite,
)
