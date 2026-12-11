package com.suixuan.app.ui.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.suixuan.app.ui.AppState
import kotlin.math.sin

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiceScreen(
    state: AppState,
    changeCount: (Int) -> Unit,
    draw: () -> Unit,
    retry: () -> Unit,
    finish: (String?) -> Unit,
) {
    val progress = toolRevealProgress(state, finish)
    val revealed = state.canRevealToolResult()
    val values = if (revealed) state.result?.values.orEmpty() else emptyList()
    val shownCount = state.result?.request?.diceCount ?: state.toolConfig.diceCount
    ToolScaffold(
        state, "让点数说话", "一到三个六面骰，适合桌游，也适合临时起意。",
        "掷一次骰子", "diceDraw", draw, retry,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("下次使用的骰子数量", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                (1..3).forEach { count ->
                    FilterChip(
                        selected = state.toolConfig.diceCount == count,
                        onClick = { changeCount(count) },
                        enabled = state.editable,
                        label = { Text("$count 个", maxLines = 1) },
                        modifier = Modifier.testTag("diceCount$count"),
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Row(Modifier.widthIn(max = 320.dp).fillMaxWidth().padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                repeat(shownCount.coerceIn(1, 3)) { index ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiceFace(
                            value = values.getOrNull(index),
                            index = index,
                            animating = state.animating && !state.reduceMotion,
                            progress = progress,
                            modifier = Modifier.widthIn(max = 112.dp).fillMaxWidth().aspectRatio(1f),
                        )
                        Text("第 ${index + 1} 个", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        ToolResultPanel(state, "选好数量，掷出第一组点数", resultText = if (revealed) {
            "${values.joinToString(" + ")} = ${values.sum()}（总和）"
        } else null)
        Text(if (revealed) "上次使用 $shownCount 个骰子。各骰独立产生点数，修改数量用于下一次。"
            else "每个骰子独立产生 1—6 点，所有点数相加得到总和。",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiceFace(value: Int?, index: Int, animating: Boolean, progress: Float, modifier: Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier.graphicsLayer {
            if (animating) rotationZ = sin(progress * Math.PI * 6 + index).toFloat() * 12f
        }.background(MaterialTheme.colorScheme.surfaceContainer, shape).border(2.dp, color, shape)
            .semantics { contentDescription = if (value != null) "第 ${index + 1} 个骰子，$value 点" else "等待揭示的骰子" },
        contentAlignment = Alignment.Center,
    ) {
        if (value == null) {
            Text("?", style = MaterialTheme.typography.headlineLarge, color = color)
        } else {
            Canvas(Modifier.fillMaxSize().padding(12.dp)) {
                val points = when (value) {
                    1 -> listOf(1 to 1)
                    2 -> listOf(0 to 0, 2 to 2)
                    3 -> listOf(0 to 0, 1 to 1, 2 to 2)
                    4 -> listOf(0 to 0, 2 to 0, 0 to 2, 2 to 2)
                    5 -> listOf(0 to 0, 2 to 0, 1 to 1, 0 to 2, 2 to 2)
                    6 -> listOf(0 to 0, 0 to 1, 0 to 2, 2 to 0, 2 to 1, 2 to 2)
                    else -> emptyList()
                }
                points.forEach { (x, y) ->
                    drawCircle(color, radius = size.minDimension * 0.075f,
                        center = Offset(size.width * (0.2f + x * 0.3f), size.height * (0.2f + y * 0.3f)))
                }
            }
        }
    }
}
