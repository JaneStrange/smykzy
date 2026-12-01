package cn.smykzy.xyfw.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import cn.smykzy.xyfw.ui.theme.InkDark
import cn.smykzy.xyfw.ui.theme.InkMid

/**
 * 桌面小组件引导。
 *
 * 小米桌面（HyperOS）的「支持小部件应用」列表是平台审核收录制，本地安装的包不会出现在那里，
 * 我们的卡片实际位于「添加小部件 → 安卓小部件 → 三明医科院」。
 * 这里用 AppWidgetManager.requestPinAppWidget 直接把卡片钉到桌面，绕过用户找入口这一步；
 * 桌面不支持直钉时退回文字说明。
 */
@Composable
fun WidgetGuideDialog(onClose: () -> Unit) {
    val context = LocalContext.current

    fun pin(label: String, cls: Class<*>) {
        // 支持的桌面（原生 Launcher）会在桌面弹出「添加」确认框；
        // 小米桌面（HyperOS）接受调用但不弹框，所以无论如何都把用户带回桌面并给出路径。
        runCatching {
            val mgr = context.getSystemService(AppWidgetManager::class.java)
            if (mgr?.isRequestPinAppWidgetSupported == true) {
                mgr.requestPinAppWidget(ComponentName(context, cls), null, null)
            }
        }
        Toast.makeText(
            context,
            "已回到桌面：长按空白处 → 小部件 → 安卓小部件",
            Toast.LENGTH_LONG,
        ).show()
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        onClose()
    }

    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier
                .background(Color.White, RoundedCornerShape(26.dp))
                .padding(horizontal = 22.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("桌面小组件", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = InkDark)
            Text(
                "把「下一节课」钉到桌面，不进 App 也能看到倒计时、教室和今日课程",
                fontSize = 13.sp,
                color = InkMid,
                textAlign = TextAlign.Center,
            )

            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = painterResource(R.drawable.widget_preview_2x2),
                    contentDescription = "2×2 小组件预览",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(112.dp).background(Color.White, RoundedCornerShape(14.dp)),
                )
                Image(
                    painter = painterResource(R.drawable.widget_preview_4x2),
                    contentDescription = "4×2 小组件预览",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(width = 200.dp, height = 112.dp)
                        .background(Color.White, RoundedCornerShape(14.dp)),
                )
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            ) {
                TextButton(onClick = { pin("2×2", Widget2x2Provider::class.java) }) {
                    Text("添加 2×2", fontSize = 15.sp)
                }
                TextButton(onClick = { pin("4×2", Widget4x2Provider::class.java) }) {
                    Text("添加 4×2", fontSize = 15.sp)
                }
            }

            Text(
                "桌面没反应？长按桌面空白处 → 小部件 → 滑到底进入「安卓小部件」→ 三明医科院",
                fontSize = 12.sp,
                color = InkMid,
                textAlign = TextAlign.Center,
            )

            TextButton(onClick = onClose) { Text("知道了", fontSize = 15.sp) }
        }
    }
}
