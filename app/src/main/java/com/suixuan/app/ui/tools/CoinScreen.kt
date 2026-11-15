package com.suixuan.app.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.suixuan.app.ui.AppState
import kotlin.math.abs
import kotlin.math.cos

@Composable
fun CoinScreen(
    state: AppState,
    draw: () -> Unit,
    retry: () -> Unit,
    finish: (String?) -> Unit,
) {
    val progress = toolRevealProgress(state, finish)
    val revealed = state.canRevealToolResult()
    val face = if (revealed) when (state.result?.values?.singleOrNull()) {
        0 -> "正"
        1 -> "反"
        else -> "选"
    } else "?"
    ToolScaffold(
        state, "一个简单的决定", "正面或反面，给犹豫一个轻巧的出口。",
        "抛一次硬币", "coinDraw", draw, retry,
    ) {
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(176.dp).graphicsLayer {
                    if (state.animating && !state.reduceMotion) {
                        rotationZ = progress * 360f
                        scaleX = 0.25f + 0.75f * abs(cos(progress * Math.PI * 4)).toFloat()
                    }
                }.background(MaterialTheme.colorScheme.secondaryContainer, CircleShape)
                    .border(3.dp, MaterialTheme.colorScheme.secondary, CircleShape)
                    .padding(12.dp).border(1.dp, MaterialTheme.colorScheme.secondary, CircleShape)
                    .semantics {
                        contentDescription = if (revealed) "硬币${state.result?.displayText}" else "等待揭示的硬币"
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(face, style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
        ToolResultPanel(state, "等你抛一次")
        Text("正反两面的机会相同。每次结果会保留在历史中。",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
