package cn.smykzy.xyfw.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.smykzy.xyfw.ui.theme.BrandGreen
import cn.smykzy.xyfw.ui.theme.BrandGreenSoft
import cn.smykzy.xyfw.ui.theme.CardWhite
import cn.smykzy.xyfw.ui.theme.InkDark
import cn.smykzy.xyfw.ui.theme.InkMid
import cn.smykzy.xyfw.ui.theme.IsDark
import cn.smykzy.xyfw.ui.theme.SageBg

/** 卡片式页面统一主题：初次设置、学习通页面共用 */
@Composable
internal fun LifeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(
        primary = BrandGreen, onPrimary = if (IsDark) Color(0xFF1C1C20) else Color.White,
        primaryContainer = BrandGreenSoft, onPrimaryContainer = BrandGreen,
        surface = CardWhite, onSurface = InkDark, onSurfaceVariant = InkMid,
        background = SageBg, onBackground = InkDark,
    ), content = content)
}

/** 圆角白卡片 */
@Composable
internal fun LifeCard(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(CardWhite).padding(20.dp), content = content)
}

/** 页面内的消息条（可带重试） */
@Composable
internal fun ServiceMessage(message: String?, error: Boolean, retry: Boolean = false, busy: Boolean = false, onRetry: () -> Unit = {}) {
    if (message != null) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (retry) TextButton(onClick = onRetry, enabled = !busy) { Text("重试", fontSize = 12.sp) }
        }
    }
}
