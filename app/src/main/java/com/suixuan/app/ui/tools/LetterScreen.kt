package com.suixuan.app.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.suixuan.app.ui.AppState
import kotlin.math.sin

@Composable
fun LetterScreen(
    state: AppState,
    draw: () -> Unit,
    retry: () -> Unit,
    finish: (String?) -> Unit,
) {
    val progress = toolRevealProgress(state, finish, durationMillis = 750)
    val revealed = state.canRevealToolResult()
    ToolScaffold(
        state, "从一个字母开始", "A—Z，二十六种同样的可能。",
        "抽一个字母", "letterDraw", draw, retry,
    ) {
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            val shape = RoundedCornerShape(32.dp)
            Box(
                Modifier.size(164.dp).graphicsLayer {
                    if (state.animating && !state.reduceMotion) {
                        val pulse = 0.94f + sin(progress * Math.PI).toFloat() * 0.06f
                        scaleX = pulse
                        scaleY = pulse
                    }
                }.background(MaterialTheme.colorScheme.surfaceContainer, shape)
                    .border(2.dp, MaterialTheme.colorScheme.primary, shape),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (revealed) state.result!!.displayText else if (state.animating) "…" else "?",
                    style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
        ToolResultPanel(state, "等你抽取第一个字母")
        Text("可以把它作为词语游戏的开头，或一个新想法的起点。切换模式不会改变转盘里的选项。",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
